package com.portket.app.service;

import com.portket.app.constant.Currency;
import com.portket.app.domain.*;
import com.portket.app.dto.GenerateReportInput;
import com.portket.app.dto.ReportInput;
import com.portket.app.dto.ReportOutput;
import com.portket.app.dto.http.DataResponse;
import com.portket.app.dto.http.ListResponse;
import com.portket.app.repository.*;
import com.portket.exception.BizException;
import com.portket.util.system.SecurityUtils;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.StringUtils;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.util.*;
import java.util.function.Function;
import java.util.stream.Collectors;

import static com.portket.exception.ErrorCode.NOT_FOUND;
import static com.portket.exception.ErrorCode.NOT_NULL;
import static com.portket.exception.ErrorCode.UNSUPPORTED_REPORT_TYPE;

/**
 * 리포트 생성/조회 서비스.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class ReportService {

    private static final BigDecimal HUNDRED = BigDecimal.valueOf(100);
    // 목표 비중과 현재 비중 차이의 임계값을 소수로 나타낸다. 0.02는 2%p다.
    private static final BigDecimal REBALANCE_THRESHOLD = new BigDecimal("0.02");
    private static final String TAX_NOTE = "세전 기준";

    private final ReportRepository reportRepository;
    private final PortfolioRepository portfolioRepository;
    private final HoldingRepository holdingRepository;
    private final TransactionRepository transactionRepository;
    private final InstrumentTagRepository instrumentTagRepository;
    private final FxConversionService fxConversionService;
    private final ObjectMapper objectMapper;

    @Transactional
    public void createReport(ReportInput input) {
        if (StringUtils.isEmpty(input.getReportType())) {
            throw new BizException("리포트 타입은 필수입니다", NOT_NULL, "reportType");
        }

        User user = SecurityUtils.getCurrentUserOrThrow();

        Portfolio portfolio = null;
        if (StringUtils.isNotEmpty(input.getPortfolioName())) {
            portfolio = portfolioRepository.findByUserAndName(user, input.getPortfolioName())
                    .orElseThrow(() -> new BizException("포트폴리오를 찾을 수 없습니다", NOT_FOUND, "portfolioName"));
        }

        Report report = Report.builder()
                .user(user)
                .portfolio(portfolio)
                .reportType(input.getReportType())
                .data(input.getData())
                .build();

        reportRepository.save(report);
    }

    @Transactional(readOnly = true)
    public ListResponse<ReportOutput> listReports(String reportType) {
        User user = SecurityUtils.getCurrentUserOrThrow();

        List<Report> reports;
        if (StringUtils.isNotEmpty(reportType)) {
            reports = reportRepository.findByUserAndReportType(user, reportType);
        } else {
            reports = reportRepository.findByUser(user);
        }

        List<ReportOutput> output = reports.stream()
                .map(ReportOutput::from)
                .toList();

        return ListResponse.<ReportOutput>builder()
                .data(output)
                .totalElements(output.size())
                .build();
    }

    @Transactional(readOnly = true)
    public DataResponse<ReportOutput> getReport(Long id) {
        User user = SecurityUtils.getCurrentUserOrThrow();

        Report report = reportRepository.findByIdAndUser(id, user)
                .orElseThrow(() -> new BizException("리포트를 찾을 수 없습니다", NOT_FOUND, "id"));

        ReportOutput data = ReportOutput.from(report);
        return DataResponse.<ReportOutput>builder().data(data).inqYn(true).build();
    }

    @Transactional
    public void deleteReport(Long id) {
        User user = SecurityUtils.getCurrentUserOrThrow();

        Report report = reportRepository.findByIdAndUser(id, user)
                .orElseThrow(() -> new BizException("리포트를 찾을 수 없습니다", NOT_FOUND, "id"));

        reportRepository.delete(report);
    }

    @Transactional
    public DataResponse<ReportOutput> generateReport(GenerateReportInput input) {
        User user = SecurityUtils.getCurrentUserOrThrow();
        Portfolio portfolio = portfolioRepository.findByUserAndName(user, input.getPortfolioName())
                .orElseThrow(() -> new BizException("포트폴리오를 찾을 수 없습니다", NOT_FOUND, "portfolioName"));

        String data = switch (input.getReportType()) {
            case PERFORMANCE -> generatePerformanceData(portfolio);
            case ALLOCATION -> generateAllocationData(portfolio);
            case REBALANCING_HISTORY -> generateRebalancingData(portfolio);
            default -> throw new BizException("자동 생성을 지원하지 않는 리포트 타입입니다", UNSUPPORTED_REPORT_TYPE, "reportType");
        };

        Report report = Report.builder()
                .user(user)
                .portfolio(portfolio)
                .reportType(input.getReportType().name())
                .data(data)
                .build();

        reportRepository.save(report);
        return DataResponse.<ReportOutput>builder().data(ReportOutput.from(report)).inqYn(true).build();
    }

    @Transactional(readOnly = true)
    public ListResponse<ReportOutput> listReportsByPortfolio(String portfolioName) {
        User user = SecurityUtils.getCurrentUserOrThrow();
        Portfolio portfolio = portfolioRepository.findByUserAndName(user, portfolioName)
                .orElseThrow(() -> new BizException("포트폴리오를 찾을 수 없습니다", NOT_FOUND, "portfolioName"));

        List<ReportOutput> output = reportRepository.findByUserAndPortfolioId(user, portfolio.getId())
                .stream().map(ReportOutput::from).toList();

        return ListResponse.<ReportOutput>builder().data(output).totalElements(output.size()).build();
    }

    // ───────── 자동 생성 내부 메서드 ─────────

    private String generatePerformanceData(Portfolio portfolio) {
        List<Holding> holdings = holdingRepository.findByPortfolio(portfolio);
        List<PortfolioInstrument> portfolioInstruments = portfolio.getPortfolioInstruments();
        Map<String, ExchangeRate> fxMap = loadFxMap(holdings);

        BigDecimal totalEvaluationKrw = BigDecimal.ZERO;
        BigDecimal totalCostKrw = BigDecimal.ZERO;
        List<Map<String, Object>> holdingDetails = new ArrayList<>();

        for (Holding h : holdings) {
            Instrument inst = h.getInstrument();
            BigDecimal currentPrice = inst.getCurrentPrice() != null ? inst.getCurrentPrice() : BigDecimal.ZERO;
            BigDecimal evalNative = currentPrice.multiply(h.getQuantity());
            BigDecimal costNative = h.getAveragePrice().multiply(h.getQuantity());

            BigDecimal evalKrw = toKrw(evalNative, inst.getCurrency(), fxMap);
            BigDecimal costKrw = toKrw(costNative, inst.getCurrency(), fxMap);

            totalEvaluationKrw = totalEvaluationKrw.add(evalKrw);
            totalCostKrw = totalCostKrw.add(costKrw);

            BigDecimal returnRate = costKrw.compareTo(BigDecimal.ZERO) > 0
                    ? evalKrw.subtract(costKrw).divide(costKrw, 4, RoundingMode.HALF_UP).multiply(HUNDRED)
                    : BigDecimal.ZERO;

            BigDecimal targetWeight = portfolioInstruments.stream()
                    .filter(pi -> pi.getInstrument().getId().equals(inst.getId()))
                    .findFirst().map(Portfoliable::getWeight).orElse(null);

            Map<String, Object> detail = new LinkedHashMap<>();
            detail.put("ticker", inst.getTicker());
            detail.put("name", inst.getName());
            detail.put("currency", inst.getCurrency().name());
            detail.put("quantity", h.getQuantity());
            detail.put("averagePrice", h.getAveragePrice());               // native
            detail.put("currentPrice", currentPrice);                       // native
            detail.put("evalAmount", evalKrw.setScale(2, RoundingMode.HALF_UP));      // KRW 환산
            detail.put("returnRate", returnRate.setScale(2, RoundingMode.HALF_UP));
            detail.put("currentWeight", h.getWeight());
            detail.put("targetWeight", targetWeight);
            holdingDetails.add(detail);
        }

        BigDecimal totalReturn = totalCostKrw.compareTo(BigDecimal.ZERO) > 0
                ? totalEvaluationKrw.subtract(totalCostKrw).divide(totalCostKrw, 4, RoundingMode.HALF_UP).multiply(HUNDRED)
                : BigDecimal.ZERO;

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("baseCurrency", "KRW");
        result.put("totalEvaluation", totalEvaluationKrw.setScale(2, RoundingMode.HALF_UP));
        result.put("totalCost", totalCostKrw.setScale(2, RoundingMode.HALF_UP));
        result.put("totalReturnRate", totalReturn.setScale(2, RoundingMode.HALF_UP));
        result.put("holdings", holdingDetails);
        result.put("taxNote", TAX_NOTE);
        return toJson(result);
    }

    private String generateAllocationData(Portfolio portfolio) {
        List<Holding> holdings = holdingRepository.findByPortfolio(portfolio);
        Map<String, ExchangeRate> fxMap = loadFxMap(holdings);

        // KRW 평가액 선계산
        Map<Long, BigDecimal> evalKrwByHoldingId = new LinkedHashMap<>();
        BigDecimal totalEval = BigDecimal.ZERO;
        for (Holding h : holdings) {
            Instrument inst = h.getInstrument();
            BigDecimal currentPrice = inst.getCurrentPrice() != null ? inst.getCurrentPrice() : BigDecimal.ZERO;
            BigDecimal evalKrw = toKrw(currentPrice.multiply(h.getQuantity()), inst.getCurrency(), fxMap);
            evalKrwByHoldingId.put(h.getId(), evalKrw);
            totalEval = totalEval.add(evalKrw);
        }

        // 태그 일괄 조회 (N+1 제거)
        List<Instrument> instruments = holdings.stream().map(Holding::getInstrument).distinct().toList();
        Map<Long, List<InstrumentTag>> tagsByInstrumentId = instruments.isEmpty()
                ? Collections.emptyMap()
                : instrumentTagRepository.findAllByInstrumentIn(instruments).stream()
                        .collect(Collectors.groupingBy(it -> it.getInstrument().getId()));

        Map<String, BigDecimal> byCountry = new LinkedHashMap<>();
        Map<String, BigDecimal> byCurrency = new LinkedHashMap<>();
        Map<String, BigDecimal> byTag = new LinkedHashMap<>();
        List<Map<String, Object>> byInstrument = new ArrayList<>();

        for (Holding h : holdings) {
            Instrument inst = h.getInstrument();
            BigDecimal evalKrw = evalKrwByHoldingId.get(h.getId());
            BigDecimal pct = totalEval.compareTo(BigDecimal.ZERO) > 0
                    ? evalKrw.divide(totalEval, 6, RoundingMode.HALF_UP)
                             .multiply(HUNDRED).setScale(4, RoundingMode.HALF_UP)
                    : BigDecimal.ZERO;

            byCountry.merge(inst.getCountry(), pct, BigDecimal::add);
            byCurrency.merge(inst.getCurrency().name(), pct, BigDecimal::add);

            Map<String, Object> instDetail = new LinkedHashMap<>();
            instDetail.put("ticker", inst.getTicker());
            instDetail.put("name", inst.getName());
            instDetail.put("currency", inst.getCurrency().name());
            instDetail.put("evalAmount", evalKrw.setScale(2, RoundingMode.HALF_UP));
            instDetail.put("weight", pct);
            byInstrument.add(instDetail);

            // 동일 종목이 여러 태그를 가지면 태그마다 전체 비중이 반영됨 — byTag 합은 100% 초과 가능.
            List<InstrumentTag> tags = tagsByInstrumentId.getOrDefault(inst.getId(), Collections.emptyList());
            for (InstrumentTag it : tags) {
                byTag.merge(it.getTag().getName(), pct, BigDecimal::add);
            }
        }

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("baseCurrency", "KRW");
        result.put("totalEvaluation", totalEval.setScale(2, RoundingMode.HALF_UP));
        result.put("byCountry", roundWeights(byCountry));
        result.put("byCurrency", roundWeights(byCurrency));
        result.put("byInstrument", byInstrument);
        result.put("byTag", roundWeights(byTag));
        result.put("taxNote", TAX_NOTE);
        return toJson(result);
    }

    /** 목표 비중과 현재 비중을 비교해 리밸런싱을 제안한다. */
    private String generateRebalancingData(Portfolio portfolio) {
        List<Holding> holdings = holdingRepository.findByPortfolio(portfolio);
        Map<String, ExchangeRate> fxMap = loadFxMap(holdings);

        Map<Long, BigDecimal> evalKrwByInstrumentId = new HashMap<>();
        Map<Long, Holding> holdingByInstrumentId = new HashMap<>();
        BigDecimal totalEval = BigDecimal.ZERO;
        for (Holding h : holdings) {
            Instrument inst = h.getInstrument();
            BigDecimal currentPrice = inst.getCurrentPrice() != null ? inst.getCurrentPrice() : BigDecimal.ZERO;
            BigDecimal evalKrw = toKrw(currentPrice.multiply(h.getQuantity()), inst.getCurrency(), fxMap);
            evalKrwByInstrumentId.merge(inst.getId(), evalKrw, BigDecimal::add);
            holdingByInstrumentId.put(inst.getId(), h);
            totalEval = totalEval.add(evalKrw);
        }

        List<Map<String, Object>> proposals = new ArrayList<>();
        Set<Long> plannedInstrumentIds = new HashSet<>();

        for (PortfolioInstrument pi : portfolio.getPortfolioInstruments()) {
            Instrument inst = pi.getInstrument();
            plannedInstrumentIds.add(inst.getId());

            // 목표 비중은 %(scale=2). decimal로 변환하여 비교.
            BigDecimal targetPct = pi.getWeight() == null ? BigDecimal.ZERO : pi.getWeight();
            BigDecimal target = targetPct.divide(HUNDRED, 6, RoundingMode.HALF_UP);

            BigDecimal evalKrw = evalKrwByInstrumentId.getOrDefault(inst.getId(), BigDecimal.ZERO);
            BigDecimal current = totalEval.compareTo(BigDecimal.ZERO) > 0
                    ? evalKrw.divide(totalEval, 6, RoundingMode.HALF_UP)
                    : BigDecimal.ZERO;

            BigDecimal diff = current.subtract(target);
            String action;
            if (diff.abs().compareTo(REBALANCE_THRESHOLD) < 0) {
                action = "HOLD";
            } else if (diff.signum() > 0) {
                action = "SELL";
            } else {
                action = "BUY";
            }

            BigDecimal amountKrw = diff.abs().multiply(totalEval).setScale(0, RoundingMode.HALF_UP);
            BigDecimal currentPrice = inst.getCurrentPrice() != null ? inst.getCurrentPrice() : BigDecimal.ZERO;
            BigDecimal currentPriceKrw = toKrw(currentPrice, inst.getCurrency(), fxMap);
            BigDecimal qtyDelta = BigDecimal.ZERO;
            if (!"HOLD".equals(action) && currentPriceKrw.compareTo(BigDecimal.ZERO) > 0) {
                // 예산/보유 초과 방지 위해 DOWN.
                qtyDelta = amountKrw.divide(currentPriceKrw, 4, RoundingMode.HALF_UP)
                        .setScale(0, RoundingMode.DOWN);
                if ("SELL".equals(action)) {
                    Holding held = holdingByInstrumentId.get(inst.getId());
                    BigDecimal heldQty = held == null ? BigDecimal.ZERO : held.getQuantity();
                    BigDecimal heldQtyDown = heldQty.setScale(0, RoundingMode.DOWN);
                    if (qtyDelta.compareTo(heldQtyDown) > 0) {
                        qtyDelta = heldQtyDown;
                    }
                }
            }

            Map<String, Object> proposal = new LinkedHashMap<>();
            proposal.put("ticker", inst.getTicker());
            proposal.put("name", inst.getName());
            proposal.put("currency", inst.getCurrency().name());
            proposal.put("action", action);
            proposal.put("currentWeight", current.multiply(HUNDRED).setScale(4, RoundingMode.HALF_UP));
            proposal.put("targetWeight", targetPct.setScale(4, RoundingMode.HALF_UP));
            proposal.put("diff", diff.multiply(HUNDRED).setScale(4, RoundingMode.HALF_UP));
            proposal.put("quantityDelta", qtyDelta);
            proposal.put("amountDeltaKrw", amountKrw);
            proposals.add(proposal);
        }

        // 목표에 없지만 보유 중인 종목(unplanned) — 계획 외 보유를 사용자에게 알림.
        for (Map.Entry<Long, Holding> entry : holdingByInstrumentId.entrySet()) {
            if (plannedInstrumentIds.contains(entry.getKey())) continue;
            Instrument inst = entry.getValue().getInstrument();
            BigDecimal evalKrw = evalKrwByInstrumentId.getOrDefault(inst.getId(), BigDecimal.ZERO);
            BigDecimal current = totalEval.compareTo(BigDecimal.ZERO) > 0
                    ? evalKrw.divide(totalEval, 6, RoundingMode.HALF_UP).multiply(HUNDRED).setScale(4, RoundingMode.HALF_UP)
                    : BigDecimal.ZERO;

            Map<String, Object> proposal = new LinkedHashMap<>();
            proposal.put("ticker", inst.getTicker());
            proposal.put("name", inst.getName());
            proposal.put("currency", inst.getCurrency().name());
            proposal.put("action", "UNPLANNED");
            proposal.put("currentWeight", current);
            proposal.put("targetWeight", BigDecimal.ZERO);
            proposal.put("diff", current);
            proposal.put("quantityDelta", BigDecimal.ZERO);
            proposal.put("amountDeltaKrw", BigDecimal.ZERO);
            proposals.add(proposal);
        }

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("portfolioName", portfolio.getName());
        result.put("baseCurrency", "KRW");
        result.put("totalEvaluation", totalEval.setScale(2, RoundingMode.HALF_UP));
        result.put("thresholdPctPoint", REBALANCE_THRESHOLD.multiply(HUNDRED));
        result.put("proposals", proposals);
        result.put("taxNote", TAX_NOTE);
        return toJson(result);
    }

    // ───────── 환율/유틸 ─────────

    // FX 환산 로직은 FxConversionService 로 추출됨. 본 서비스는 위임만 한다.
    private Map<String, ExchangeRate> loadFxMap(List<Holding> holdings) {
        return fxConversionService.loadFxMapForHoldings(holdings);
    }

    private BigDecimal toKrw(BigDecimal nativeAmount, Currency from, Map<String, ExchangeRate> fxMap) {
        return fxConversionService.toKrw(nativeAmount, from, fxMap);
    }

    private Map<String, BigDecimal> roundWeights(Map<String, BigDecimal> map) {
        Map<String, BigDecimal> rounded = new LinkedHashMap<>();
        map.forEach((k, v) -> rounded.put(k, v.setScale(4, RoundingMode.HALF_UP)));
        return rounded;
    }

    private String toJson(Object obj) {
        try {
            return objectMapper.writeValueAsString(obj);
        } catch (JsonProcessingException e) {
            throw new RuntimeException("리포트 데이터 직렬화 실패", e);
        }
    }
}
