package com.portket.app.service;

import com.portket.app.domain.Balance;
import com.portket.app.domain.Instrument;
import com.portket.app.domain.User;
import com.portket.app.dto.BalanceListInquiryInput;
import com.portket.app.dto.BalanceListInquiryOutput;
import com.portket.app.dto.BalanceSaveInput;
import com.portket.app.finder.BalanceFinder;
import com.portket.app.finder.InstrumentFinder;
import com.portket.app.repository.BalanceRepository;
import com.portket.app.repository.UserRepository;
import com.portket.exception.BizException;
import com.portket.exception.ErrorCode;
import com.portket.util.finance.FinancialCalculator;
import com.portket.app.dto.record.UpdateResult;
import com.portket.util.system.SecurityUtils;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.Objects;

@Service
@RequiredArgsConstructor
public class BalanceService {

    private final BalanceRepository balanceRepository;
    private final BalanceFinder balanceFinder;
    private final InstrumentFinder instrumentFinder;
    private final UserRepository userRepository;

    @Transactional
    public void save(BalanceSaveInput input) {
        save(input, SecurityUtils.getCurrentUserOrThrow());
    }

    @Transactional
    public void save(BalanceSaveInput input, User user) {
        Objects.requireNonNull(user, "user is required");
        Instrument instrument = instrumentFinder.validTicker(input.getTicker());

        Balance balance = balanceFinder.getBalanceOrNull(instrument, user);

        if (balance == null) {
            UpdateResult result = FinancialCalculator.updateBalance(
                    BigDecimal.ZERO, BigDecimal.ZERO,
                    input.getQuantity(), input.getAveragePrice(), input.getTransactionType());
            if (result.quantity().signum() == 0) return;
            balance = Balance.builder()
                    .user(user)
                    .instrument(instrument)
                    .quantity(result.quantity())
                    .averagePrice(result.averagePrice())
                    .build();
            balanceRepository.save(balance);
        } else {
            UpdateResult result = FinancialCalculator.updateBalance(
                    balance.getQuantity(), balance.getAveragePrice(),
                    input.getQuantity(), input.getAveragePrice(),
                    input.getTransactionType()
            );

            balance.changeQuantityAndAveragePrice(result.quantity(), result.averagePrice());
        }
    }

    @Transactional
    public void create(BalanceSaveInput input) {

        User authenticatedUser = SecurityUtils.getCurrentUserOrThrow();
        // 거래 원장 재계산과 같은 사용자 잠금을 사용한다. snapshot 최초 생성도
        // 거래 저장과 경쟁해 원장으로 설명되지 않는 잔고를 만들지 않게 한다.
        User user = userRepository.findByIdForUpdate(authenticatedUser.getId())
                .orElseThrow(() -> new IllegalArgumentException("사용자를 찾을 수 없습니다."));
        Instrument instrument = instrumentFinder.validTicker(input.getTicker());
        Balance balance = balanceFinder.getBalanceOrNull(instrument, user);

        if (balance == null) {
            save(input, user);
        } else {
            throw new BizException("Balance already exists for this instrument", ErrorCode.INVALID_REQUEST, 
                    String.format("ticker: %s", input.getTicker()));
        }
    }

    @Transactional(readOnly = true)
    public BalanceListInquiryOutput list(BalanceListInquiryInput input) {
        return balanceFinder.list(input);
    }
}
