package com.portket.app.repository;

import com.portket.app.domain.RebalancePolicy;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;

public interface RebalancePolicyRepository extends JpaRepository<RebalancePolicy, Long> {
    Optional<RebalancePolicy> findByPortfolioId(Long portfolioId);
}
