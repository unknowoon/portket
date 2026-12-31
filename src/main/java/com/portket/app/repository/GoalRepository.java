package com.portket.app.repository;

import com.portket.app.domain.Goal;
import com.portket.app.domain.Portfolio;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;

public interface GoalRepository extends JpaRepository<Goal, Long> {
    Optional<Goal> findByUserId(Long userId);
    boolean existsByUserId(Long userId);
    boolean existsByPortfolio(Portfolio portfolio);
}
