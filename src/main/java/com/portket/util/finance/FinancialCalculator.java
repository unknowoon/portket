package com.portket.util.finance;

import com.portket.app.constant.TransactionType;
import com.portket.app.dto.record.UpdateResult;

import java.math.BigDecimal;
import java.math.RoundingMode;

/**
 * 금융 관련 계산 유틸리티 클래스.
 * 인스턴스 생성을 막기 위해 private 생성자를 가지고 있으며,
 * 모든 메서드는 stateless 하게 static 으로 제공됩니다.
 */
public final class FinancialCalculator {

    // 인스턴스화를 막습니다.
    private FinancialCalculator() {
        throw new AssertionError("Cannot instantiate utility class");
    }

    /**
     * 거래금액과 거래수량을 이용해 평균 가격을 계산합니다. (반올림 2자리)
     *
     * @param amount 거래 총 금액
     * @param quantity 거래 수량
     * @return 평균 가격 (수량이 0이면 0 반환)
     */
    public static BigDecimal calculateAveragePrice(BigDecimal amount, BigDecimal quantity) {
        if (quantity == null || BigDecimal.ZERO.compareTo(quantity) == 0) {
            return BigDecimal.ZERO;
        }
        return amount.divide(quantity, 2, RoundingMode.HALF_UP);
    }

    /**
     * 거래 평균 가격과 거래 수량을 이용하여 거래 총 금액을 계산합니다.
     *
     * @param averagePrice 거래 평균 가격
     * @param quantity 거래 수량
     * @return 거래 총 금액 (평균 가격이나 수량이 null 이거나 수량이 0이면 0 반환)
     */
    public static BigDecimal calculateTotalPrice(BigDecimal averagePrice, BigDecimal quantity) {
        if (averagePrice == null || quantity == null || BigDecimal.ZERO.compareTo(quantity) == 0) {
            return BigDecimal.ZERO;
        }
        return averagePrice.multiply(quantity);
    }

    /**
     * 현재 잔고와 거래 정보를 바탕으로 잔고를 업데이트합니다.
     * 거래 유형별 분기:
     *   BUY  → 수량 증가, 평균가 재계산(이동평균법)
     *   SELL → 수량 감소, 평균가 유지(매도는 평단가 불변)
     *   DIVIDEND/DEPOSIT/WITHDRAWAL/FEE/TAX → 종목 수량·평단가 모두 불변
     *     (현금 흐름·비용은 종목 도메인 무관 — 별 현금 모델에서 처리)
     * null 거래 유형은 IllegalArgumentException.
     *
     * @param nowQuantity 현재 수량
     * @param nowAveragePrice 현재 평균 가격
     * @param transactionQuantity 거래 수량
     * @param transactionPrice 거래 가격
     * @param transactionType 거래 유형
     * @return 업데이트 결과(새로운 수량 및 평균 가격)
     */
    public static UpdateResult updateBalance(BigDecimal nowQuantity, BigDecimal nowAveragePrice,
                                             BigDecimal transactionQuantity, BigDecimal transactionPrice,
                                             TransactionType transactionType) {
        if (transactionType == null) {
            throw new IllegalArgumentException("거래 유형이 null 입니다.");
        }

        return switch (transactionType) {
            case BUY -> {
                BigDecimal nowTotalPrice = nowAveragePrice.multiply(nowQuantity);
                BigDecimal transactionTotalPrice = transactionPrice.multiply(transactionQuantity);
                BigDecimal quantity = nowQuantity.add(transactionQuantity);
                BigDecimal totalPrice = nowTotalPrice.add(transactionTotalPrice);
                // 평균 가격 = 총 금액 / 총 수량
                BigDecimal averagePrice = calculateAveragePrice(totalPrice, quantity);
                yield new UpdateResult(quantity, averagePrice);
            }
            case SELL -> {
                BigDecimal quantity = nowQuantity.subtract(transactionQuantity);
                if (quantity.compareTo(BigDecimal.ZERO) < 0) {
                    throw new IllegalArgumentException(
                            String.format("보유 수량 부족: 보유 %s, 매도 요청 %s", nowQuantity, transactionQuantity));
                }
                // 매도 시 평균 가격은 변경되지 않음
                yield new UpdateResult(quantity, nowAveragePrice);
            }
            // 현금 배당, 입출금, 수수료와 세금은 종목의 보유 수량과 평균단가를 바꾸지 않는다.
            case DIVIDEND, DEPOSIT, WITHDRAWAL, FEE, TAX -> new UpdateResult(nowQuantity, nowAveragePrice);
        };
    }
}