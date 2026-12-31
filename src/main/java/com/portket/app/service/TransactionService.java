package com.portket.app.service;

import com.portket.app.constant.TransactionType;
import com.portket.app.domain.*;
import com.portket.app.dto.*;
import com.portket.app.dto.http.PaginatedResponse;
import com.portket.app.dto.record.UpdateResult;
import com.portket.app.finder.BalanceFinder;
import com.portket.app.finder.HoldingFinder;
import com.portket.app.finder.InstrumentFinder;
import com.portket.app.finder.PortfolioFinder;
import com.portket.app.finder.TransactionFinder;
import com.portket.app.repository.BalanceRepository;
import com.portket.app.repository.HoldingRepository;
import com.portket.app.repository.TransactionRepository;
import com.portket.app.repository.UserRepository;
import com.portket.exception.BizException;
import com.portket.exception.PortfolioInputException;
import com.portket.exception.ErrorCode;
import com.portket.util.finance.FinancialCalculator;
import com.portket.util.system.SecurityUtils;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;

@Service
@RequiredArgsConstructor
public class TransactionService {

    private static final Comparator<Transaction> CHRONOLOGICAL_ORDER = Comparator
            .comparing(Transaction::getTransactionDate).thenComparing(Transaction::getId);

    private final TransactionFinder transactionFinder;
    private final TransactionRepository transactionRepository;
    private final InstrumentFinder instrumentFinder;
    private final PortfolioFinder portfolioFinder;
    private final HoldingFinder holdingFinder;
    private final HoldingService holdingService;
    private final BalanceFinder balanceFinder;
    private final HoldingRepository holdingRepository;
    private final BalanceRepository balanceRepository;
    private final UserRepository userRepository;
    private final NavSeriesCacheInvalidator navSeriesCacheInvalidator;

    @Transactional
    public void save(TransactionInput input) {
        save(input, SecurityUtils.getCurrentUserOrThrow());
    }

    /** 명시 사용자 경로도 동일한 잠금·소유권·원장 검증을 거친다. */
    @Transactional
    public void save(TransactionInput input, User scopedUser) {
        User user = lockUser(scopedUser);
        validateInput(input);
        Portfolio portfolio = portfolioFinder.validOwner(input.getPortfolioName(), user);
        Instrument instrument = instrumentFinder.validTicker(input.getTicker());
        Snapshot snapshot = loadSnapshot(user, portfolio, instrument);

        // JPA managed entity는 flush 뒤에도 요청의 초과 소수 자릿수를 보존한다.
        // PostgreSQL NUMERIC에 저장되는 값으로 먼저 맞춰 이후 replay와 일치시킨다.
        Transaction transaction = transactionRepository.save(Transaction.builder()
                .user(user)
                .portfolio(portfolio)
                .instrument(instrument)
                .transactionType(input.getTransactionType())
                .quantity(input.getQuantity().setScale(4, RoundingMode.HALF_UP))
                .amount(input.getAmount().setScale(2, RoundingMode.HALF_UP))
                .transactionDate(input.getTransactionDate())
                .build());

        List<Transaction> transactions = new ArrayList<>(snapshot.transactions());
        transactions.add(transaction);
        applyReplay(user, portfolio, instrument, snapshot, transactions);
    }

    @Transactional(readOnly = true)
    public PaginatedResponse<TransactionListInquiryOutput> list(TransactionListInquiryInput input) {
        User user = SecurityUtils.getCurrentUserOrThrow();
        return transactionFinder.list(input, user.getId());
    }

    @Transactional(readOnly = true)
    public List<TransactionListInquiryOutput> recent(int limit) {
        User user = SecurityUtils.getCurrentUserOrThrow();
        return transactionFinder.recent(user.getId(), limit);
    }

    @Transactional
    public void delete(Long transactionId) {
        User user = lockUser(SecurityUtils.getCurrentUserOrThrow());
        Transaction transaction = transactionRepository.findById(transactionId)
                .orElseThrow(() -> new IllegalArgumentException("거래를 찾을 수 없습니다."));
        if (!Objects.equals(transaction.getUser().getId(), user.getId())) {
            throw new IllegalArgumentException("다른 사용자의 거래는 삭제할 수 없습니다.");
        }

        Portfolio portfolio = transaction.getPortfolio();
        validatePortfolio(portfolio, user);
        Instrument instrument = transaction.getInstrument();
        Snapshot snapshot = loadSnapshot(user, portfolio, instrument);
        List<Transaction> remaining = snapshot.transactions().stream()
                .filter(tx -> !Objects.equals(tx.getId(), transactionId)).toList();

        // 검증·재계산이 실패하면 삭제도 집계 변경도 같은 트랜잭션에서 롤백한다.
        applyReplay(user, portfolio, instrument, snapshot, remaining);
        transactionRepository.delete(transaction);
    }

    private User lockUser(User user) {
        Objects.requireNonNull(user, "user is required");
        return userRepository.findByIdForUpdate(user.getId())
                .orElseThrow(() -> new IllegalArgumentException("사용자를 찾을 수 없습니다."));
    }

    private void validateInput(TransactionInput input) {
        if (input == null || input.getTransactionType() == null || input.getTransactionDate() == null
                || input.getQuantity() == null || input.getAmount() == null) {
            throw new IllegalArgumentException("거래 유형·거래일·수량·총액은 필수입니다.");
        }
        if (input.getQuantity().compareTo(new BigDecimal("0.01")) < 0 || input.getAmount().signum() < 0) {
            throw new IllegalArgumentException("거래 수량은 0.01 이상, 총액은 0 이상이어야 합니다.");
        }
    }

    private Snapshot loadSnapshot(User user, Portfolio portfolio, Instrument instrument) {
        List<Transaction> transactions = transactionRepository
                .findByUserAndInstrumentOrderByTransactionDateAscIdAsc(user, instrument);
        for (Transaction transaction : transactions) {
            validatePortfolio(transaction.getPortfolio(), user);
        }
        Holding holding = holdingFinder.getHoldingOrNullByPortfolioAndInstrument(portfolio, instrument);
        Balance balance = balanceFinder.getBalanceOrNull(instrument, user);
        if (holding != null) {
            validateQuantity(holding.getQuantity(), netQuantity(inPortfolio(transactions, portfolio)),
                    4, instrument, "포트폴리오 보유");
        }
        if (balance != null) {
            validateQuantity(balance.getQuantity(), netQuantity(transactions), 2, instrument, "전체 잔고");
        }
        return new Snapshot(transactions, holding, balance);
    }

    private void validatePortfolio(Portfolio portfolio, User user) {
        if (portfolio == null) {
            throw new BizException(ErrorCode.INVALID_REQUEST,
                    "포트폴리오가 연결되지 않은 과거 거래가 있습니다. 거래 소속을 확인한 뒤 다시 시도해 주세요.");
        }
        if (!Objects.equals(portfolio.getUser().getId(), user.getId())) {
            throw new BizException(ErrorCode.INVALID_REQUEST,
                    "거래의 포트폴리오 소유자가 일치하지 않아 변경할 수 없습니다.");
        }
    }

    private void validateQuantity(BigDecimal stored, BigDecimal ledger, int scale,
                                  Instrument instrument, String scope) {
        if (stored.compareTo(ledger.setScale(scale, RoundingMode.HALF_UP)) != 0) {
            throw new BizException(ErrorCode.INVALID_REQUEST,
                    instrument.getTicker() + "의 " + scope + " 수량과 거래 이력이 일치하지 않습니다. "
                            + "기존 보유와 거래 이력을 확인한 뒤 다시 시도해 주세요.");
        }
    }

    /** 이전 평균단가·날짜순 유효성은 guard에 쓰지 않는다. 정정 요청이 이를 복구할 수 있다. */
    private BigDecimal netQuantity(List<Transaction> transactions) {
        BigDecimal quantity = BigDecimal.ZERO;
        for (Transaction tx : transactions) {
            quantity = switch (tx.getTransactionType()) {
                case BUY -> quantity.add(tx.getQuantity());
                case SELL -> quantity.subtract(tx.getQuantity());
                default -> quantity;
            };
        }
        return quantity;
    }

    private List<Transaction> inPortfolio(List<Transaction> transactions, Portfolio portfolio) {
        return transactions.stream()
                .filter(tx -> Objects.equals(tx.getPortfolio().getId(), portfolio.getId())).toList();
    }

    private void applyReplay(User user, Portfolio portfolio, Instrument instrument,
                             Snapshot snapshot, List<Transaction> transactions) {
        UpdateResult holdingResult = replay(inPortfolio(transactions, portfolio), instrument);
        UpdateResult balanceResult = replay(transactions, instrument);

        Holding holding = snapshot.holding();
        BigDecimal holdingQuantity = holdingResult.quantity().setScale(4, RoundingMode.HALF_UP);
        if (holding == null && holdingQuantity.signum() > 0) {
            holding = holdingRepository.save(Holding.builder().portfolio(portfolio).instrument(instrument)
                    .quantity(holdingQuantity).averagePrice(holdingResult.averagePrice())
                    .weight(BigDecimal.ZERO).build());
        } else if (holding != null) {
            holding.changeQuantityAndAveragePrice(holdingQuantity, holdingResult.averagePrice());
        }

        Balance balance = snapshot.balance();
        BigDecimal balanceQuantity = balanceResult.quantity().setScale(2, RoundingMode.HALF_UP);
        if (balance == null && balanceQuantity.signum() > 0) {
            balanceRepository.save(Balance.builder().user(user).instrument(instrument)
                    .quantity(balanceQuantity).averagePrice(balanceResult.averagePrice()).build());
        } else if (balance != null) {
            balance.changeQuantityAndAveragePrice(balanceQuantity, balanceResult.averagePrice());
        }

        if (holding != null) holdingService.recalculateWeight(portfolio);
        navSeriesCacheInvalidator.invalidateAfterCommit(user.getId());
    }

    private UpdateResult replay(List<Transaction> transactions, Instrument instrument) {
        UpdateResult state = new UpdateResult(BigDecimal.ZERO, BigDecimal.ZERO);
        for (Transaction tx : transactions.stream().sorted(CHRONOLOGICAL_ORDER).toList()) {
            BigDecimal price = FinancialCalculator.calculateAveragePrice(tx.getAmount(), tx.getQuantity());
            try {
                state = FinancialCalculator.updateBalance(state.quantity(), state.averagePrice(),
                        tx.getQuantity(), price, tx.getTransactionType());
            } catch (IllegalArgumentException exception) {
                if (tx.getTransactionType() == TransactionType.SELL
                        && state.quantity().compareTo(tx.getQuantity()) < 0) {
                    throw PortfolioInputException.insufficientQuantity(tx.getTransactionDate(),
                            instrument.getTicker(), state.quantity(), tx.getQuantity());
                }
                throw exception;
            }
        }
        return state;
    }

    private record Snapshot(List<Transaction> transactions, Holding holding, Balance balance) { }
}
