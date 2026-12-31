package com.portket.app.repository;

import com.portket.app.domain.Instrument;
import com.portket.app.domain.Portfolio;
import com.portket.app.domain.Transaction;
import com.portket.app.domain.User;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface TransactionRepository extends JpaRepository<Transaction, Long> {
    List<Transaction> findByUserAndInstrumentIn(User user, List<Instrument> instruments);
    List<Transaction> findByUserAndInstrumentOrderByTransactionDateAscIdAsc(User user, Instrument instrument);
    List<Transaction> findByUserAndPortfolioAndInstrumentOrderByTransactionDateAscIdAsc(
            User user, Portfolio portfolio, Instrument instrument);
    boolean existsByUserAndInstrumentAndPortfolioIsNull(User user, Instrument instrument);
    List<Transaction> findByUserOrderByTransactionDateAscIdAsc(User user);
    boolean existsByPortfolio(Portfolio portfolio);
}
