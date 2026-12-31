package com.portket.app.service;

import com.portket.app.domain.Portfolio;
import com.portket.app.domain.RebalanceProposal;
import com.portket.app.domain.User;
import com.portket.app.dto.RebalanceProposalOutput;
import com.portket.app.dto.RebalancingInput;
import com.portket.app.dto.RebalancingOutput;
import com.portket.app.finder.PortfolioFinder;
import com.portket.app.repository.RebalanceProposalRepository;
import com.portket.exception.BizException;
import com.portket.exception.ErrorCode;
import com.portket.util.system.SecurityUtils;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

/**
 * 리밸런싱 추천 스냅샷 CRUD.
 *
 * <p>create() 는 RebalancingService.calculateRebalancing 의 결과를 그대로 영속화한다.
 * 거래(transactions) 는 절대 만들지 않는다 — 추천과 실거래는 완전히 분리된 도메인이다.</p>
 */
@Service
@RequiredArgsConstructor
public class RebalanceProposalService {

    private final RebalanceProposalRepository repository;
    private final RebalancingService rebalancingService;
    private final PortfolioFinder portfolioFinder;
    private final ObjectMapper objectMapper;

    @Transactional
    public RebalanceProposalOutput create(RebalancingInput input) {
        User user = SecurityUtils.getCurrentUserOrThrow();
        Portfolio portfolio = portfolioFinder.validOwnerById(input.getPortfolioId(), user);

        RebalancingOutput recommendation = rebalancingService.calculateRebalancing(input);

        RebalanceProposal proposal = RebalanceProposal.builder()
                .portfolio(portfolio)
                .user(user)
                .totalInvestmentAmount(recommendation.getTotalInvestmentAmount())
                .totalCost(recommendation.getTotalCost())
                .items(writeJson(recommendation.getItems(), "리밸런싱 항목"))
                .appliedTauAbs(recommendation.getAppliedTauAbs())
                .appliedTauRel(recommendation.getAppliedTauRel())
                .overallAction(recommendation.getAction())
                .breaches(writeJson(recommendation.getBreaches(), "이탈 자산군 목록"))
                .assetClassItems(writeJson(recommendation.getAssetClassItems(), "자산군 항목"))
                .asOf(recommendation.getAsOf())
                .amountCurrency(recommendation.getAmountCurrency())
                .targetsRenormalized(recommendation.isTargetsRenormalized())
                .unpricedInstruments(writeJson(recommendation.getUnpricedInstruments(), "평가 불가 종목 목록"))
                .componentItems(writeJson(recommendation.getComponentItems(), "목표별 진단"))
                .tradePlanAvailable(recommendation.isTradePlanAvailable())
                .tradePlanUnavailableReason(recommendation.getTradePlanUnavailableReason())
                .build();
        proposal = repository.save(proposal);
        return RebalanceProposalOutput.from(proposal, objectMapper);
    }

    private String writeJson(Object value, String label) {
        try {
            return objectMapper.writeValueAsString(value);
        } catch (JsonProcessingException e) {
            throw new BizException(ErrorCode.INTERNAL_SERVER_ERROR,
                    label + " 직렬화 실패: " + e.getMessage());
        }
    }

    @Transactional(readOnly = true)
    public List<RebalanceProposalOutput> list(Long portfolioId) {
        User user = SecurityUtils.getCurrentUserOrThrow();
        portfolioFinder.validOwnerById(portfolioId, user); // 소유 검증
        return repository.findByPortfolioIdOrderByCreatedAtDesc(portfolioId).stream()
                .map(p -> RebalanceProposalOutput.from(p, objectMapper))
                .toList();
    }

    @Transactional(readOnly = true)
    public RebalanceProposalOutput get(Long id) {
        User user = SecurityUtils.getCurrentUserOrThrow();
        RebalanceProposal proposal = repository.findByIdAndUserId(id, user.getId())
                .orElseThrow(() -> new BizException(ErrorCode.NOT_FOUND,
                        "리밸런싱 제안을 찾을 수 없습니다."));
        return RebalanceProposalOutput.from(proposal, objectMapper);
    }
}
