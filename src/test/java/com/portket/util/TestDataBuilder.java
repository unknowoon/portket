package com.portket.util;

import com.portket.app.domain.*;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;

import com.portket.app.repository.ExchangeRateRepository;

public class TestDataBuilder {

    private static final AtomicInteger SEQ = new AtomicInteger(0);

    private static String uid() {
        return UUID.randomUUID().toString().substring(0, 8);
    }

    public static User createUser() {
        String id = uid();
        return User.builder()
                .email("test-" + id + "@example.com")
                .name("Test User " + id)
                .provider(com.portket.app.constant.AuthProvider.GOOGLE)
                .build();
    }

    public static User createUser(String email, String name) {
        return User.builder()
                .email(email)
                .name(name)
                .provider(com.portket.app.constant.AuthProvider.GOOGLE)
                .build();
    }
    
    public static Portfolio createPortfolio(User user) {
        return Portfolio.builder()
                .name("Test Portfolio " + uid())
                .user(user)
                .build();
    }
    
    public static Instrument createInstrument(String ticker, String name, BigDecimal price) {
        String unique = uid().substring(0, 5).toUpperCase();
        return Instrument.builder()
                .ticker(ticker + unique)
                .name(name + " " + unique)
                .currentPrice(price)
                .currency(com.portket.app.constant.Currency.USD)
                .market("NASDAQ")
                .country("US")
                .assetClass(com.portket.app.constant.AssetClass.STOCK)
                .build();
    }

    public static Instrument createInstrument(
            String ticker, String name, BigDecimal price,
            com.portket.app.constant.AssetClass assetClass,
            com.portket.app.constant.Sector sector,
            com.portket.app.constant.Region region) {
        String unique = uid().substring(0, 5).toUpperCase();
        return Instrument.builder()
                .ticker(ticker + unique)
                .name(name + " " + unique)
                .currentPrice(price)
                .currency(com.portket.app.constant.Currency.USD)
                .market("NASDAQ")
                .country("US")
                .assetClass(assetClass)
                .sector(sector)
                .region(region)
                .build();
    }
    
    public static Transaction createTransaction(User user, Instrument instrument, String type, BigDecimal quantity, BigDecimal price) {
        return Transaction.builder()
                .user(user)
                .instrument(instrument)
                .transactionType(com.portket.app.constant.TransactionType.valueOf(type))
                .quantity(quantity)
                .amount(quantity.multiply(price))
                .transactionDate(LocalDate.now())
                .build();
    }
    
    public static Holding createHolding(Portfolio portfolio, Instrument instrument, BigDecimal quantity, BigDecimal avgPrice) {
        return Holding.builder()
                .portfolio(portfolio)
                .instrument(instrument)
                .quantity(quantity)
                .averagePrice(avgPrice)
                .build();
    }
    
    public static Balance createBalance(User user, Instrument instrument, BigDecimal quantity, BigDecimal avgPrice) {
        return Balance.builder()
                .user(user)
                .instrument(instrument)
                .quantity(quantity)
                .averagePrice(avgPrice)
                .build();
    }
    
    public static PortfolioInstrument createPortfolioInstrument(Portfolio portfolio, Instrument instrument, BigDecimal weight) {
        return PortfolioInstrument.builder()
                .portfolio(portfolio)
                .instrument(instrument)
                .weight(weight)
                .build();
    }

    public static ExchangeRate seedUsdKrwRate(ExchangeRateRepository repo, BigDecimal close) {
        LocalDate today = LocalDate.now();
        return repo.findByCurrencyPairAndRateDate("USDKRW", today)
                .map(existing -> {
                    existing.updateClose(close);
                    return repo.save(existing);
                })
                .orElseGet(() -> repo.save(ExchangeRate.builder()
                        .currencyPair("USDKRW")
                        .rateDate(today)
                        .close(close)
                        .build()));
    }
}
