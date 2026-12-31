package com.portket.app.service;

import com.portket.app.domain.Portfolio;
import com.portket.app.domain.RebalancePolicy;
import com.portket.app.domain.User;
import com.portket.app.dto.RebalancePolicyInput;
import com.portket.app.dto.RebalancePolicyOutput;
import com.portket.app.finder.PortfolioFinder;
import com.portket.app.repository.RebalancePolicyRepository;
import com.portket.app.service.support.RebalanceBands;
import com.portket.util.system.SecurityUtils;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;

/**
 * 리밸런싱 정책(이중 밴드: τ_abs·τ_rel) 조회·갱신.
 *
 * <p>정책 행이 없는 포트폴리오는 GET 시 기본값(targetBand=5.00 %p, driftThreshold=25.00 %)
 * 으로 응답하며 isDefault=true. PUT 은 행이 없으면 INSERT, 있으면 UPDATE (upsert).</p>
 */
@Service
@RequiredArgsConstructor
public class RebalancePolicyService {

    private static final BigDecimal DEFAULT_BAND  = RebalanceBands.DEFAULT_TAU_ABS;  // τ_abs, %p
    private static final BigDecimal DEFAULT_DRIFT = RebalanceBands.DEFAULT_TAU_REL;  // τ_rel, %

    private final RebalancePolicyRepository repository;
    private final PortfolioFinder portfolioFinder;

    @Transactional(readOnly = true)
    public RebalancePolicyOutput get(Long portfolioId) {
        User user = SecurityUtils.getCurrentUserOrThrow();
        portfolioFinder.validOwnerById(portfolioId, user); // 소유 검증
        return repository.findByPortfolioId(portfolioId)
                .map(RebalancePolicyOutput::from)
                .orElseGet(() -> RebalancePolicyOutput.defaults(portfolioId));
    }

    @Transactional
    public RebalancePolicyOutput upsert(Long portfolioId, RebalancePolicyInput input) {
        User user = SecurityUtils.getCurrentUserOrThrow();
        Portfolio portfolio = portfolioFinder.validOwnerById(portfolioId, user);

        RebalancePolicy policy = repository.findByPortfolioId(portfolioId).orElse(null);

        if (policy == null) {
            BigDecimal band  = input.getTargetBand()     != null ? input.getTargetBand()     : DEFAULT_BAND;
            BigDecimal drift = input.getDriftThreshold() != null ? input.getDriftThreshold() : DEFAULT_DRIFT;
            policy = RebalancePolicy.builder()
                    .portfolio(portfolio)
                    .targetBand(band)
                    .driftThreshold(drift)
                    .build();
            policy = repository.save(policy);
        } else {
            policy.updateThresholds(input.getTargetBand(), input.getDriftThreshold());
        }
        return RebalancePolicyOutput.from(policy);
    }
}
