package com.portket.app.repository;

import com.portket.app.domain.Dividend;
import com.portket.app.domain.Portfolio;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface DividendRepository extends JpaRepository<Dividend, Long> {
    List<Dividend> findByUserIdAndInstrumentIdOrderByPayDateDesc(Long userId, Long instrumentId);
    boolean existsByPortfolio(Portfolio portfolio);
}
