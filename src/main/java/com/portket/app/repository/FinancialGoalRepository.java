package com.portket.app.repository;

import com.portket.app.domain.FinancialGoal;
import com.portket.app.domain.Portfolio;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface FinancialGoalRepository extends JpaRepository<FinancialGoal, Long> {
    List<FinancialGoal> findByUserIdOrderByDeadlineAsc(Long userId);
    Optional<FinancialGoal> findByIdAndUserId(Long id, Long userId);
    Optional<FinancialGoal> findByUserIdAndName(Long userId, String name);
    boolean existsByPortfolio(Portfolio portfolio);
}
