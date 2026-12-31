package com.portket.app.service;

import com.portket.app.constant.Currency;
import com.portket.app.constant.TransactionType;
import com.portket.app.domain.*;
import com.portket.app.dto.TransactionInput;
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
import com.portket.util.system.SecurityUtils;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.MockedStatic;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.same;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
@DisplayName("TransactionService 원장 재계산")
class TransactionServiceTest {

    @Mock private TransactionRepository transactionRepository;
    @Mock private TransactionFinder transactionFinder;
    @Mock private InstrumentFinder instrumentFinder;
    @Mock private PortfolioFinder portfolioFinder;
    @Mock private HoldingFinder holdingFinder;
    @Mock private HoldingService holdingService;
    @Mock private BalanceFinder balanceFinder;
    @Mock private HoldingRepository holdingRepository;
    @Mock private BalanceRepository balanceRepository;
    @Mock private UserRepository userRepository;
    @Mock private NavSeriesCacheInvalidator navSeriesCacheInvalidator;
    @InjectMocks private TransactionService transactionService;

    private User user;
    private Portfolio portfolio;
    private Instrument instrument;
    private final LocalDate today = LocalDate.of(2026, 10, 6);

    @BeforeEach
    void setUp() {
        user = User.builder().id(1L).email("test@example.com").name("Test User").build();
        portfolio = Portfolio.builder().id(1L).name("Test Portfolio").user(user).build();
        instrument = Instrument.builder().id(1L).ticker("AAPL").name("Apple Inc.")
                .currentPrice(new BigDecimal("150")).country("US").market("NASDAQ")
                .currency(Currency.USD).build();
        when(userRepository.findByIdForUpdate(user.getId())).thenReturn(Optional.of(user));
    }

    @Test @DisplayName("최초 매수는 원장을 저장하고 Holding과 Balance를 만든다")
    void save_Buy_Success() {
        prepareSave();
        when(holdingRepository.save(any(Holding.class))).thenAnswer(call -> call.getArgument(0));

        withUser(() -> transactionService.save(input(TransactionType.BUY, "10", "1500", today)));

        ArgumentCaptor<Transaction> tx = ArgumentCaptor.forClass(Transaction.class);
        verify(transactionRepository).save(tx.capture());
        assertThat(tx.getValue().getPortfolio()).isSameAs(portfolio);
        assertThat(tx.getValue().getUser()).isSameAs(user);
        ArgumentCaptor<Holding> holding = ArgumentCaptor.forClass(Holding.class);
        verify(holdingRepository).save(holding.capture());
        assertThat(holding.getValue().getQuantity()).isEqualByComparingTo("10");
        assertThat(holding.getValue().getAveragePrice()).isEqualByComparingTo("150");
        ArgumentCaptor<Balance> balance = ArgumentCaptor.forClass(Balance.class);
        verify(balanceRepository).save(balance.capture());
        assertThat(balance.getValue().getQuantity()).isEqualByComparingTo("10");
        assertThat(balance.getValue().getAveragePrice()).isEqualByComparingTo("150");
        verify(holdingService).recalculateWeight(same(portfolio));
        verify(navSeriesCacheInvalidator).invalidateAfterCommit(user.getId());
        var order = inOrder(userRepository, transactionRepository, holdingFinder, balanceFinder);
        order.verify(userRepository).findByIdForUpdate(user.getId());
        order.verify(transactionRepository).findByUserAndInstrumentOrderByTransactionDateAscIdAsc(user, instrument);
        order.verify(holdingFinder).getHoldingOrNullByPortfolioAndInstrument(portfolio, instrument);
        order.verify(balanceFinder).getBalanceOrNull(instrument, user);
    }

    @Test @DisplayName("매도는 날짜순 원장의 수량만 줄이고 평균단가를 유지한다")
    void save_Sell_Success() {
        prepareSave();
        Holding holding = holding("10", "150");
        Balance balance = balance("10", "150");
        history(List.of(tx(1L, portfolio, TransactionType.BUY, "10", "1500", today.minusDays(1))), holding, balance);

        transactionService.save(input(TransactionType.SELL, "5", "900", today), user);

        assertThat(holding.getQuantity()).isEqualByComparingTo("5");
        assertThat(holding.getAveragePrice()).isEqualByComparingTo("150");
        assertThat(balance.getQuantity()).isEqualByComparingTo("5");
        assertThat(balance.getAveragePrice()).isEqualByComparingTo("150");
        verifyNoInteractions(holdingRepository, balanceRepository);
    }

    @Test @DisplayName("늦게 입력한 중간 날짜 매수는 기존 매도 전에 반영한다")
    void save_BackdatedBuy_ReplaysByDate() {
        prepareSave();
        Holding holding = holding("5", "100");
        Balance balance = balance("5", "100");
        history(List.of(tx(1L, portfolio, TransactionType.BUY, "10", "1000", today.minusDays(2)),
                tx(2L, portfolio, TransactionType.SELL, "5", "750", today)), holding, balance);

        transactionService.save(input(TransactionType.BUY, "10", "2000", today.minusDays(1)), user);

        assertThat(holding.getQuantity()).isEqualByComparingTo("15");
        assertThat(holding.getAveragePrice()).isEqualByComparingTo("150");
        assertThat(balance.getAveragePrice()).isEqualByComparingTo("150");
    }

    @Test @DisplayName("같은 거래일의 신규 매수는 기존 매도 뒤에 반영한다")
    void save_SameDay_UsesIdOrder() {
        prepareSave();
        Holding holding = holding("5", "100");
        Balance balance = balance("5", "100");
        history(List.of(tx(1L, portfolio, TransactionType.BUY, "10", "1000", today),
                tx(2L, portfolio, TransactionType.SELL, "5", "750", today)), holding, balance);

        transactionService.save(input(TransactionType.BUY, "10", "2000", today), user);

        assertThat(holding.getQuantity()).isEqualByComparingTo("15");
        assertThat(holding.getAveragePrice()).isEqualByComparingTo("166.67");
        assertThat(balance.getAveragePrice()).isEqualByComparingTo("166.67");
    }

    @Test @DisplayName("최초 매수보다 앞선 매도는 현재 잔고가 있어도 날짜와 종목을 명시해 거절한다")
    void save_BackdatedOversell_LeavesSnapshotsUnchanged() {
        prepareSave();
        Holding holding = holding("10", "100");
        Balance balance = balance("10", "100");
        history(List.of(tx(1L, portfolio, TransactionType.BUY, "10", "1000", today)), holding, balance);

        assertThatThrownBy(() -> transactionService.save(input(TransactionType.SELL, "1", "100", today.minusDays(1)), user))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("2026-10-05 AAPL").hasMessageContaining("보유 수량 부족");
        assertThat(holding.getQuantity()).isEqualByComparingTo("10");
        assertThat(balance.getQuantity()).isEqualByComparingTo("10");
        verifyNoInteractions(holdingService, holdingRepository, balanceRepository, navSeriesCacheInvalidator);
        // 신규 원장 row rollback은 실제 PostgreSQL 통합 테스트가 검증한다.
    }

    @Test @DisplayName("명시 사용자 경로는 SecurityContext 없이 원장과 집계를 갱신한다")
    void save_ExplicitUser_DoesNotReadSecurityContext() {
        prepareSave();
        when(holdingRepository.save(any(Holding.class))).thenAnswer(call -> call.getArgument(0));
        try (MockedStatic<SecurityUtils> security = mockStatic(SecurityUtils.class)) {
            transactionService.save(input(TransactionType.BUY, "10", "1500", today), user);
            security.verifyNoInteractions();
        }
        verify(navSeriesCacheInvalidator).invalidateAfterCommit(user.getId());
    }

    @Test @DisplayName("저장 정밀도로 원장과 수량을 맞춰 다음 replay와 같은 값을 만든다")
    void save_NormalizesStoredPrecision() {
        prepareSave();
        when(holdingRepository.save(any(Holding.class))).thenAnswer(call -> call.getArgument(0));
        transactionService.save(input(TransactionType.BUY, "1.00005", "1.005", today), user);
        ArgumentCaptor<Transaction> tx = ArgumentCaptor.forClass(Transaction.class);
        verify(transactionRepository).save(tx.capture());
        assertThat(tx.getValue().getQuantity()).isEqualByComparingTo("1.0001");
        assertThat(tx.getValue().getAmount()).isEqualByComparingTo("1.01");
        ArgumentCaptor<Holding> holding = ArgumentCaptor.forClass(Holding.class);
        verify(holdingRepository).save(holding.capture());
        assertThat(holding.getValue().getQuantity()).isEqualByComparingTo("1.0001");
        assertThat(holding.getValue().getAveragePrice()).isEqualByComparingTo("1.01");
        ArgumentCaptor<Balance> balance = ArgumentCaptor.forClass(Balance.class);
        verify(balanceRepository).save(balance.capture());
        assertThat(balance.getValue().getQuantity()).isEqualByComparingTo("1.00");
    }

    @Test @DisplayName("거래 저장 실패 - 포트폴리오 없음")
    void save_PortfolioNotFound() {
        when(portfolioFinder.validOwner(portfolio.getName(), user))
                .thenThrow(new IllegalArgumentException("포트폴리오를 찾을 수 없습니다"));
        assertThatThrownBy(() -> transactionService.save(input(TransactionType.BUY, "10", "1000", today), user))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("포트폴리오를 찾을 수 없습니다");
        verifyNoInteractions(transactionRepository, holdingRepository, balanceRepository, navSeriesCacheInvalidator);
    }

    @Test @DisplayName("총액이 빠진 요청은 원장에 쓰기 전에 명확히 거절한다")
    void save_MissingAmount_IsRejectedBeforeWriting() {
        TransactionInput invalid = TransactionInput.builder().portfolioName(portfolio.getName())
                .ticker(instrument.getTicker()).transactionType(TransactionType.BUY)
                .quantity(BigDecimal.ONE).transactionDate(today).build();
        assertThatThrownBy(() -> transactionService.save(invalid, user))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("총액은 필수");
        verifyNoInteractions(transactionRepository, holdingFinder, balanceFinder,
                holdingRepository, balanceRepository, navSeriesCacheInvalidator);
    }

    @Test @DisplayName("거래 저장 실패 - 상품 없음")
    void save_InstrumentNotFound() {
        when(portfolioFinder.validOwner(portfolio.getName(), user)).thenReturn(portfolio);
        when(instrumentFinder.validTicker(instrument.getTicker()))
                .thenThrow(new IllegalArgumentException("상품을 찾을 수 없습니다"));
        assertThatThrownBy(() -> transactionService.save(input(TransactionType.BUY, "10", "1000", today), user))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("상품을 찾을 수 없습니다");
        verifyNoInteractions(transactionRepository, holdingRepository, balanceRepository, navSeriesCacheInvalidator);
    }

    @Test @DisplayName("유일한 매수를 삭제하면 기존 두 snapshot을 0으로 만든다")
    void delete_Buy_RestoresHoldingAndBalance() {
        Transaction buy = tx(1L, portfolio, TransactionType.BUY, "10", "1500", today);
        when(transactionRepository.findById(1L)).thenReturn(Optional.of(buy));
        Holding holding = holding("10", "150");
        Balance balance = balance("10", "150");
        history(List.of(buy), holding, balance);
        withUser(() -> transactionService.delete(1L));
        verify(transactionRepository).delete(same(buy));
        assertThat(holding.getQuantity()).isZero();
        assertThat(holding.getAveragePrice()).isZero();
        assertThat(balance.getQuantity()).isZero();
        assertThat(balance.getAveragePrice()).isZero();
    }

    @Test @DisplayName("매도를 삭제하면 원장 기준 매수 수량과 평균을 복원한다")
    void delete_Sell_RestoresQuantity() {
        Transaction buy = tx(1L, portfolio, TransactionType.BUY, "10", "1500", today.minusDays(1));
        Transaction sell = tx(2L, portfolio, TransactionType.SELL, "3", "360", today);
        when(transactionRepository.findById(2L)).thenReturn(Optional.of(sell));
        Holding holding = holding("7", "150");
        Balance balance = balance("7", "150");
        history(List.of(buy, sell), holding, balance);
        withUser(() -> transactionService.delete(2L));
        assertThat(holding.getQuantity()).isEqualByComparingTo("10");
        assertThat(holding.getAveragePrice()).isEqualByComparingTo("150");
        assertThat(balance.getQuantity()).isEqualByComparingTo("10");
    }

    @Test @DisplayName("중간 매수를 삭제하면 남은 원장으로 전체 평균을 복원한다")
    void delete_MiddleTransaction_RecalculatesCorrectly() {
        Transaction first = tx(1L, portfolio, TransactionType.BUY, "10", "1000", today.minusDays(2));
        Transaction middle = tx(2L, portfolio, TransactionType.BUY, "5", "600", today.minusDays(1));
        Transaction last = tx(3L, portfolio, TransactionType.BUY, "10", "800", today);
        when(transactionRepository.findById(2L)).thenReturn(Optional.of(middle));
        Holding holding = holding("25", "96");
        Balance balance = balance("25", "96");
        history(List.of(first, middle, last), holding, balance);
        withUser(() -> transactionService.delete(2L));
        assertThat(holding.getQuantity()).isEqualByComparingTo("20");
        assertThat(holding.getAveragePrice()).isEqualByComparingTo("90");
        assertThat(balance.getAveragePrice()).isEqualByComparingTo("90");
    }

    @Test @DisplayName("거래 삭제 실패 - 다른 사용자의 거래")
    void delete_OtherUsersTransaction_ThrowsException() {
        User other = User.builder().id(2L).build();
        Transaction tx = Transaction.builder().id(99L).user(other).build();
        when(transactionRepository.findById(99L)).thenReturn(Optional.of(tx));
        withUser(() -> assertThatThrownBy(() -> transactionService.delete(99L))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("다른 사용자"));
        verifyNoInteractions(holdingFinder, balanceFinder, navSeriesCacheInvalidator);
        verify(transactionRepository, never()).delete(any());
    }

    @Test @DisplayName("거래 삭제 실패 - 존재하지 않는 거래")
    void delete_NotFound_ThrowsException() {
        withUser(() -> assertThatThrownBy(() -> transactionService.delete(999L))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("거래를 찾을 수 없습니다"));
        verifyNoInteractions(holdingFinder, balanceFinder, navSeriesCacheInvalidator);
    }

    @Test @DisplayName("같은 종목의 다른 포트폴리오를 바꾸지 않고 사용자 Balance만 합산한다")
    void delete_IsolatesPortfolioAndRecalculatesUserBalance() {
        Portfolio other = Portfolio.builder().id(2L).name("Retirement").user(user).build();
        Transaction deleted = tx(1L, portfolio, TransactionType.BUY, "10", "1500", today);
        Transaction own = tx(2L, portfolio, TransactionType.BUY, "2", "200", today);
        Transaction otherTx = tx(3L, other, TransactionType.BUY, "5", "1000", today);
        Holding holding = holding("12", "141.67");
        Balance balance = balance("17", "158.82");
        when(transactionRepository.findById(1L)).thenReturn(Optional.of(deleted));
        history(List.of(deleted, own, otherTx), holding, balance);
        withUser(() -> transactionService.delete(1L));
        assertThat(holding.getQuantity()).isEqualByComparingTo("2");
        assertThat(holding.getAveragePrice()).isEqualByComparingTo("100");
        assertThat(balance.getQuantity()).isEqualByComparingTo("7");
        assertThat(balance.getAveragePrice()).isEqualByComparingTo("171.43");
        verify(holdingFinder).getHoldingOrNullByPortfolioAndInstrument(same(portfolio), same(instrument));
        verifyNoMoreInteractions(holdingFinder);
        verify(holdingService).recalculateWeight(same(portfolio));
        verify(holdingService, never()).recalculateWeight(same(other));
        verifyNoInteractions(holdingRepository, balanceRepository);
    }

    @Test @DisplayName("소속 불명인 삭제 대상 거래는 모든 값을 보존한다")
    void delete_UnassignedTransaction_LeavesEverythingUnchanged() {
        Transaction legacy = tx(1L, null, TransactionType.BUY, "10", "1500", today);
        when(transactionRepository.findById(1L)).thenReturn(Optional.of(legacy));
        withUser(() -> assertThatThrownBy(() -> transactionService.delete(1L))
                .isInstanceOf(BizException.class)
                .satisfies(error -> assertThat(((BizException) error).getAdditionalMessage()).contains("포트폴리오가 연결되지 않은")));
        verifyNoInteractions(holdingFinder, holdingService, balanceFinder, navSeriesCacheInvalidator);
        verify(transactionRepository, never()).delete(any());
    }

    @Test @DisplayName("같은 종목의 다른 소속 불명 이력이 있으면 삭제도 거절한다")
    void delete_WithUnassignedHistory_LeavesEverythingUnchanged() {
        Transaction target = tx(1L, portfolio, TransactionType.BUY, "10", "1000", today);
        Transaction legacy = tx(2L, null, TransactionType.BUY, "5", "500", today);
        when(transactionRepository.findById(1L)).thenReturn(Optional.of(target));
        when(transactionRepository.findByUserAndInstrumentOrderByTransactionDateAscIdAsc(user, instrument))
                .thenReturn(List.of(target, legacy));
        withUser(() -> assertThatThrownBy(() -> transactionService.delete(1L)).isInstanceOf(BizException.class));
        verifyNoInteractions(holdingFinder, holdingService, balanceFinder, navSeriesCacheInvalidator);
        verify(transactionRepository, never()).delete(any());
    }

    @Test @DisplayName("매수 삭제가 이후 초과 매도를 만들면 삭제·집계 변경을 하지 않는다")
    void delete_ThatWouldOversellPortfolio_DoesNotChangeState() {
        Transaction buy = tx(1L, portfolio, TransactionType.BUY, "10", "1500", today);
        Transaction sell = tx(2L, portfolio, TransactionType.SELL, "5", "750", today);
        when(transactionRepository.findById(1L)).thenReturn(Optional.of(buy));
        Holding holding = holding("5", "150");
        Balance balance = balance("5", "150");
        history(List.of(buy, sell), holding, balance);
        withUser(() -> assertThatThrownBy(() -> transactionService.delete(1L))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("보유 수량 부족"));
        assertThat(holding.getQuantity()).isEqualByComparingTo("5");
        assertThat(balance.getQuantity()).isEqualByComparingTo("5");
        verify(transactionRepository, never()).delete(any());
        verifyNoInteractions(holdingService, holdingRepository, balanceRepository, navSeriesCacheInvalidator);
    }

    @Test @DisplayName("0 snapshot이라도 원장 수량이 다르면 임의로 덮어쓰지 않는다")
    void delete_ZeroSnapshotMismatch_IsRejected() {
        Transaction buy = tx(1L, portfolio, TransactionType.BUY, "10", "1000", today);
        when(transactionRepository.findById(1L)).thenReturn(Optional.of(buy));
        Holding holding = holding("0", "0");
        Balance balance = balance("10", "100");
        history(List.of(buy), holding, balance);
        withUser(() -> assertThatThrownBy(() -> transactionService.delete(1L))
                .isInstanceOf(BizException.class)
                .satisfies(error -> assertThat(((BizException) error).getAdditionalMessage()).contains("수량과 거래 이력이 일치하지 않습니다")));
        verify(transactionRepository, never()).delete(any());
        assertThat(holding.getQuantity()).isZero();
        assertThat(balance.getQuantity()).isEqualByComparingTo("10");
        verifyNoInteractions(holdingService, navSeriesCacheInvalidator);
    }

    private void prepareSave() {
        when(portfolioFinder.validOwner(portfolio.getName(), user)).thenReturn(portfolio);
        when(instrumentFinder.validTicker(instrument.getTicker())).thenReturn(instrument);
        when(transactionRepository.save(any(Transaction.class))).thenAnswer(call -> {
            Transaction value = call.getArgument(0);
            return Transaction.builder().id(100L).user(value.getUser()).portfolio(value.getPortfolio())
                    .instrument(value.getInstrument()).transactionType(value.getTransactionType())
                    .quantity(value.getQuantity()).amount(value.getAmount()).transactionDate(value.getTransactionDate()).build();
        });
    }

    private void history(List<Transaction> transactions, Holding holding, Balance balance) {
        when(transactionRepository.findByUserAndInstrumentOrderByTransactionDateAscIdAsc(user, instrument))
                .thenReturn(transactions);
        when(holdingFinder.getHoldingOrNullByPortfolioAndInstrument(portfolio, instrument)).thenReturn(holding);
        when(balanceFinder.getBalanceOrNull(instrument, user)).thenReturn(balance);
    }

    private TransactionInput input(TransactionType type, String quantity, String amount, LocalDate date) {
        return TransactionInput.builder().portfolioName(portfolio.getName()).ticker(instrument.getTicker())
                .transactionType(type).quantity(new BigDecimal(quantity)).amount(new BigDecimal(amount))
                .transactionDate(date).build();
    }

    private Transaction tx(Long id, Portfolio owner, TransactionType type, String quantity, String amount, LocalDate date) {
        return Transaction.builder().id(id).user(user).portfolio(owner).instrument(instrument)
                .transactionType(type).quantity(new BigDecimal(quantity)).amount(new BigDecimal(amount))
                .transactionDate(date).build();
    }

    private Holding holding(String quantity, String average) {
        return Holding.builder().portfolio(portfolio).instrument(instrument).quantity(new BigDecimal(quantity))
                .averagePrice(new BigDecimal(average)).weight(BigDecimal.ZERO).build();
    }

    private Balance balance(String quantity, String average) {
        return Balance.builder().user(user).instrument(instrument).quantity(new BigDecimal(quantity))
                .averagePrice(new BigDecimal(average)).build();
    }

    private void withUser(Runnable operation) {
        try (MockedStatic<SecurityUtils> security = mockStatic(SecurityUtils.class)) {
            security.when(SecurityUtils::getCurrentUserOrThrow).thenReturn(user);
            operation.run();
        }
    }
}
