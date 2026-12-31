package com.portket.app.repository;

import com.portket.app.domain.Holding;
import com.portket.app.domain.Instrument;
import com.portket.app.domain.Portfolio;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;

public interface HoldingRepository extends JpaRepository<Holding, Long> {
    Optional<Holding> findByPortfolioAndInstrument(Portfolio portfolio, Instrument instrument);
    List<Holding> findByPortfolioInAndInstrument(List<Portfolio> portfolios, Instrument instrument);
    List<Holding> findByPortfolio(Portfolio portfolio);
    boolean existsByPortfolioAndQuantityNot(Portfolio portfolio, BigDecimal quantity);

    @Modifying(flushAutomatically = true)
    @Query("delete from Holding h where h.portfolio = :portfolio and h.quantity = 0")
    int deleteZeroQuantityByPortfolio(@Param("portfolio") Portfolio portfolio);
}
