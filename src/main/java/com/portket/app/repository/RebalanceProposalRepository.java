package com.portket.app.repository;

import com.portket.app.domain.RebalanceProposal;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface RebalanceProposalRepository extends JpaRepository<RebalanceProposal, Long> {
    List<RebalanceProposal> findByPortfolioIdOrderByCreatedAtDesc(Long portfolioId);
    Optional<RebalanceProposal> findByIdAndUserId(Long id, Long userId);
}
