package com.portket.app.service;

import com.portket.app.constant.TransactionType;
import com.portket.app.domain.Balance;
import com.portket.app.domain.Instrument;
import com.portket.app.domain.User;
import com.portket.app.dto.BalanceSaveInput;
import com.portket.app.finder.BalanceFinder;
import com.portket.app.finder.InstrumentFinder;
import com.portket.app.repository.BalanceRepository;
import com.portket.app.repository.UserRepository;
import com.portket.exception.BizException;
import com.portket.util.system.SecurityUtils;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.MockedStatic;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.util.Optional;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
@DisplayName("BalanceService 테스트")
class BalanceServiceTest {

    @Mock
    private BalanceRepository balanceRepository;

    @Mock
    private BalanceFinder balanceFinder;

    @Mock
    private InstrumentFinder instrumentFinder;

    @Mock
    private UserRepository userRepository;

    @InjectMocks
    private BalanceService balanceService;

    private User testUser;
    private Instrument testInstrument;
    private Balance testBalance;

    @BeforeEach
    void setUp() {
        testUser = User.builder()
                .id(1L)
                .email("test@example.com")
                .name("Test User")
                .build();

        testInstrument = Instrument.builder()
                .id(1L)
                .ticker("AAPL")
                .name("Apple Inc.")
                .currentPrice(new BigDecimal("150.00"))
                .currency(com.portket.app.constant.Currency.USD)
                .market("NASDAQ")
                .country("US")
                .build();

        testBalance = Balance.builder()
                .id(1L)
                .user(testUser)
                .instrument(testInstrument)
                .quantity(new BigDecimal("10"))
                .averagePrice(new BigDecimal("140.00"))
                .build();
    }

    @Test
    @DisplayName("잔고 저장 성공 - 신규 생성")
    void save_NewBalance_Success() {
        BalanceSaveInput input = BalanceSaveInput.builder()
                .ticker("AAPL")
                .transactionType(TransactionType.BUY)
                .quantity(new BigDecimal("10"))
                .averagePrice(new BigDecimal("150.00"))
                .build();

        try (MockedStatic<SecurityUtils> mocked = mockStatic(SecurityUtils.class)) {
            mocked.when(SecurityUtils::getCurrentUserOrThrow).thenReturn(testUser);
            when(instrumentFinder.validTicker("AAPL")).thenReturn(testInstrument);
            when(balanceFinder.getBalanceOrNull(testInstrument, testUser)).thenReturn(null);
            when(balanceRepository.save(any(Balance.class))).thenReturn(testBalance);

            balanceService.save(input);

            verify(balanceRepository, times(1)).save(any(Balance.class));
        }
    }

    @Test
    @DisplayName("잔고 저장 성공 - 기존 잔고 업데이트 (매수)")
    void save_UpdateExisting_Buy() {
        BalanceSaveInput input = BalanceSaveInput.builder()
                .ticker("AAPL")
                .transactionType(TransactionType.BUY)
                .quantity(new BigDecimal("5"))
                .averagePrice(new BigDecimal("160.00"))
                .build();

        try (MockedStatic<SecurityUtils> mocked = mockStatic(SecurityUtils.class)) {
            mocked.when(SecurityUtils::getCurrentUserOrThrow).thenReturn(testUser);
            when(instrumentFinder.validTicker("AAPL")).thenReturn(testInstrument);
            when(balanceFinder.getBalanceOrNull(testInstrument, testUser)).thenReturn(testBalance);

            balanceService.save(input);

            // 기존 잔고가 있으므로 repository.save 호출하지 않음 (엔티티 직접 변경)
            verify(balanceRepository, never()).save(any(Balance.class));
        }
    }

    @Test
    @DisplayName("잔고 생성 실패 - 이미 존재하는 잔고")
    void create_AlreadyExists() {
        BalanceSaveInput input = BalanceSaveInput.builder()
                .ticker("AAPL")
                .transactionType(TransactionType.BUY)
                .quantity(new BigDecimal("10"))
                .averagePrice(new BigDecimal("150.00"))
                .build();

        try (MockedStatic<SecurityUtils> mocked = mockStatic(SecurityUtils.class)) {
            mocked.when(SecurityUtils::getCurrentUserOrThrow).thenReturn(testUser);
            when(userRepository.findByIdForUpdate(testUser.getId())).thenReturn(Optional.of(testUser));
            when(instrumentFinder.validTicker("AAPL")).thenReturn(testInstrument);
            when(balanceFinder.getBalanceOrNull(testInstrument, testUser)).thenReturn(testBalance);

            assertThatThrownBy(() -> balanceService.create(input))
                    .isInstanceOf(BizException.class)
                    .hasMessageContaining("Balance already exists");
        }
    }

    @Test
    @DisplayName("잔고 생성 성공 - 신규")
    void create_NewBalance_Success() {
        BalanceSaveInput input = BalanceSaveInput.builder()
                .ticker("AAPL")
                .transactionType(TransactionType.BUY)
                .quantity(new BigDecimal("10"))
                .averagePrice(new BigDecimal("150.00"))
                .build();

        try (MockedStatic<SecurityUtils> mocked = mockStatic(SecurityUtils.class)) {
            mocked.when(SecurityUtils::getCurrentUserOrThrow).thenReturn(testUser);
            when(userRepository.findByIdForUpdate(testUser.getId())).thenReturn(Optional.of(testUser));
            when(instrumentFinder.validTicker("AAPL")).thenReturn(testInstrument);
            when(balanceFinder.getBalanceOrNull(testInstrument, testUser)).thenReturn(null);
            when(balanceRepository.save(any(Balance.class))).thenReturn(testBalance);

            balanceService.create(input);

            verify(balanceRepository, times(1)).save(any(Balance.class));
            var order = inOrder(userRepository, instrumentFinder, balanceFinder);
            order.verify(userRepository).findByIdForUpdate(testUser.getId());
            order.verify(instrumentFinder).validTicker("AAPL");
            order.verify(balanceFinder).getBalanceOrNull(testInstrument, testUser);
        }
    }

    @Test
    @DisplayName("명시 사용자 저장은 SecurityContext 없이 해당 사용자의 잔고만 갱신한다")
    void save_ExplicitUser_DoesNotReadSecurityContext() {
        BalanceSaveInput input = BalanceSaveInput.builder().ticker("AAPL")
                .transactionType(TransactionType.BUY).quantity(new BigDecimal("5"))
                .averagePrice(new BigDecimal("160")).build();
        when(instrumentFinder.validTicker("AAPL")).thenReturn(testInstrument);
        when(balanceFinder.getBalanceOrNull(testInstrument, testUser)).thenReturn(testBalance);

        try (MockedStatic<SecurityUtils> security = mockStatic(SecurityUtils.class)) {
            balanceService.save(input, testUser);
            security.verifyNoInteractions();
        }

        assertThat(testBalance.getQuantity()).isEqualByComparingTo("15");
        assertThat(testBalance.getAveragePrice()).isEqualByComparingTo("146.67");
    }

    @Test
    @DisplayName("잔고 없는 최초 매도는 양수 잔고로 생성되지 않는다")
    void save_FirstSell_DoesNotCreateBalance() {
        BalanceSaveInput input = BalanceSaveInput.builder().ticker("AAPL")
                .transactionType(TransactionType.SELL).quantity(BigDecimal.ONE)
                .averagePrice(new BigDecimal("150")).build();
        when(instrumentFinder.validTicker("AAPL")).thenReturn(testInstrument);

        assertThatThrownBy(() -> balanceService.save(input, testUser))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("보유 수량 부족");
        verify(balanceRepository, never()).save(any());
    }

    @Test
    @DisplayName("잔고 없는 최초 배당은 종목 잔고를 생성하지 않는다")
    void save_FirstDividend_DoesNotCreateBalance() {
        BalanceSaveInput input = BalanceSaveInput.builder().ticker("AAPL")
                .transactionType(TransactionType.DIVIDEND).quantity(BigDecimal.ONE)
                .averagePrice(new BigDecimal("5")).build();
        when(instrumentFinder.validTicker("AAPL")).thenReturn(testInstrument);

        balanceService.save(input, testUser);

        verify(balanceRepository, never()).save(any());
    }
}
