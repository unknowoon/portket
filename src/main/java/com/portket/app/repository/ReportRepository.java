package com.portket.app.repository;

import com.portket.app.domain.Report;
import com.portket.app.domain.User;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface ReportRepository extends JpaRepository<Report, Long> {
    List<Report> findByUser(User user);
    List<Report> findByUserAndReportType(User user, String reportType);
    Optional<Report> findByIdAndUser(Long id, User user);
    List<Report> findByUserAndPortfolioId(User user, Long portfolioId);
}
