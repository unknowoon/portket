package com.portket.app.dto;

import com.portket.app.domain.RebalanceProposal;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

/**
 * 리밸런싱 추천 스냅샷 응답.
 */
@Getter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class RebalanceProposalOutput {

    private Long id;
    private Long portfolioId;
    private String portfolioName;
    private BigDecimal totalInvestmentAmount;
    private BigDecimal totalCost;
    private List<RebalancingOutput.RebalancingItem> items;
    private Instant createdAt;

    // ── 감사 맥락 — 과거 행은 null ──
    private BigDecimal appliedTauAbs;
    private BigDecimal appliedTauRel;
    private String overallAction;
    private List<String> breaches;
    private List<RebalancingOutput.AssetClassItem> assetClassItems;
    private Instant asOf;
    /** 금액 필드 통화 — 신규 스냅샷 "KRW", 과거 행 null(native 불명). */
    private String amountCurrency;
    private Boolean targetsRenormalized;
    private List<RebalancingOutput.UnpricedInstrument> unpricedInstruments;
    /** 과거 스냅샷에서는 null. */
    private List<RebalancingOutput.ComponentItem> componentItems;
    private Boolean tradePlanAvailable;
    private String tradePlanUnavailableReason;

    public static RebalanceProposalOutput from(RebalanceProposal p, ObjectMapper mapper) {
        List<RebalancingOutput.RebalancingItem> items =
                readJson(mapper, p.getItems(), new TypeReference<>() {});

        // 이전 스냅샷에 판정 필드가 없으면 기본값을 쓰지 않고 저장된 값으로 판정한다.
        for (RebalancingOutput.RebalancingItem item : items) {
            if (item.getPriced() == null) {
                item.setPriced(item.getCurrentValue() != null);
            }
            if (item.getAssetClassBreached() == null) {
                item.setAssetClassBreached(item.isBreached());
            }
        }

        List<String> breaches = p.getBreaches() == null ? null
                : readJson(mapper, p.getBreaches(), new TypeReference<>() {});
        List<RebalancingOutput.AssetClassItem> assetClassItems = p.getAssetClassItems() == null ? null
                : readJson(mapper, p.getAssetClassItems(), new TypeReference<>() {});
        List<RebalancingOutput.UnpricedInstrument> unpricedInstruments = p.getUnpricedInstruments() == null ? null
                : readJson(mapper, p.getUnpricedInstruments(), new TypeReference<>() {});
        List<RebalancingOutput.ComponentItem> componentItems = p.getComponentItems() == null ? null
                : readJson(mapper, p.getComponentItems(), new TypeReference<>() {});

        return RebalanceProposalOutput.builder()
                .id(p.getId())
                .portfolioId(p.getPortfolio().getId())
                .portfolioName(p.getPortfolio().getName())
                .totalInvestmentAmount(p.getTotalInvestmentAmount())
                .totalCost(p.getTotalCost())
                .items(items)
                .createdAt(p.getCreatedAt())
                .appliedTauAbs(p.getAppliedTauAbs())
                .appliedTauRel(p.getAppliedTauRel())
                .overallAction(p.getOverallAction())
                .breaches(breaches)
                .assetClassItems(assetClassItems)
                .asOf(p.getAsOf())
                .amountCurrency(p.getAmountCurrency())
                .targetsRenormalized(p.getTargetsRenormalized())
                .unpricedInstruments(unpricedInstruments)
                .componentItems(componentItems)
                .tradePlanAvailable(p.getTradePlanAvailable())
                .tradePlanUnavailableReason(p.getTradePlanUnavailableReason())
                .build();
    }

    private static <T> T readJson(ObjectMapper mapper, String json, TypeReference<T> type) {
        try {
            return mapper.readValue(json, type);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("Failed to deserialize rebalance proposal payload", e);
        }
    }
}
