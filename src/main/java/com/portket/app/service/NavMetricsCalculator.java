package com.portket.app.service;

import com.portket.app.dto.record.NavPoint;
import com.portket.app.dto.record.NavSummary;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.List;

/**
 * NAV / 벤치마크 시계열로부터 summary 산식 계산.
 *
 * 가정:
 *  - points는 시간순 정렬된 NAV(KRW). 빈도는 호출자가 downsample한 결과 그대로.
 *  - 무위험 수익률 0 (Sharpe).
 *  - benchmarkPoints는 첫 영업일=100으로 정규화된 시리즈 (NavSeriesService 약속).
 */
@Component
public class NavMetricsCalculator {

    private static final BigDecimal HUNDRED = BigDecimal.valueOf(100);
    private static final int TRADING_DAYS_PER_YEAR = 252;

    public NavSummary compute(List<NavPoint> points, List<NavPoint> benchmarkPoints) {
        if (points == null || points.size() < 2) {
            return new NavSummary(
                    BigDecimal.ZERO, BigDecimal.ZERO, null, BigDecimal.ZERO, null,
                    benchmarkPoints == null ? null : BigDecimal.ZERO
            );
        }

        BigDecimal first = points.get(0).value();
        BigDecimal last = points.get(points.size() - 1).value();
        if (first == null || first.signum() == 0) {
            // 시작 NAV가 0이면 비율 계산 불가 → 모두 null/0
            return new NavSummary(
                    BigDecimal.ZERO, BigDecimal.ZERO, null, BigDecimal.ZERO, null,
                    benchmarkPoints == null ? null : null
            );
        }

        int n = points.size();

        // totalReturn
        double ratio = last.doubleValue() / first.doubleValue();
        BigDecimal totalReturnPct = round2(BigDecimal.valueOf((ratio - 1.0) * 100.0));

        // annualizedReturn = (last/first)^(252/n) - 1
        double annualized = Math.pow(ratio, (double) TRADING_DAYS_PER_YEAR / n) - 1.0;
        BigDecimal annualizedReturnPct = round2(BigDecimal.valueOf(annualized * 100.0));

        // volatility = stddev(daily_return) × √252
        double[] returns = new double[n - 1];
        for (int i = 1; i < n; i++) {
            double prev = points.get(i - 1).value().doubleValue();
            double cur = points.get(i).value().doubleValue();
            returns[i - 1] = (prev == 0.0) ? 0.0 : (cur / prev) - 1.0;
        }
        BigDecimal volatilityPct = null;
        Double std = stddev(returns);
        if (std != null) {
            volatilityPct = round2(BigDecimal.valueOf(std * Math.sqrt(TRADING_DAYS_PER_YEAR) * 100.0));
        }

        // maxDrawdown — peak-tracking (음수)
        double peak = points.get(0).value().doubleValue();
        double maxDd = 0.0;
        for (NavPoint p : points) {
            double v = p.value().doubleValue();
            if (v > peak) peak = v;
            if (peak > 0) {
                double dd = (v - peak) / peak;
                if (dd < maxDd) maxDd = dd;
            }
        }
        BigDecimal maxDrawdownPct = round2(BigDecimal.valueOf(maxDd * 100.0));

        // sharpe = annualizedReturn / volatility (rf=0)
        BigDecimal sharpe = null;
        if (volatilityPct != null && volatilityPct.signum() != 0) {
            sharpe = annualizedReturnPct.divide(volatilityPct, 4, RoundingMode.HALF_UP);
        }

        // alpha = annualizedReturn(NAV) - annualizedReturn(benchmark)
        BigDecimal alpha = null;
        if (benchmarkPoints != null && benchmarkPoints.size() >= 2) {
            BigDecimal bFirst = benchmarkPoints.get(0).value();
            BigDecimal bLast = benchmarkPoints.get(benchmarkPoints.size() - 1).value();
            if (bFirst != null && bFirst.signum() != 0) {
                double bRatio = bLast.doubleValue() / bFirst.doubleValue();
                int bn = benchmarkPoints.size();
                double bAnn = Math.pow(bRatio, (double) TRADING_DAYS_PER_YEAR / bn) - 1.0;
                BigDecimal bAnnPct = BigDecimal.valueOf(bAnn * 100.0);
                alpha = round2(BigDecimal.valueOf(annualized * 100.0).subtract(bAnnPct));
            }
        }

        return new NavSummary(
                totalReturnPct,
                annualizedReturnPct,
                volatilityPct,
                maxDrawdownPct,
                sharpe,
                alpha
        );
    }

    private Double stddev(double[] xs) {
        if (xs.length < 2) return null;
        double sum = 0.0;
        for (double x : xs) sum += x;
        double mean = sum / xs.length;
        double sq = 0.0;
        for (double x : xs) sq += (x - mean) * (x - mean);
        return Math.sqrt(sq / (xs.length - 1)); // 표본표준편차
    }

    private BigDecimal round2(BigDecimal v) {
        return v.setScale(2, RoundingMode.HALF_UP);
    }
}
