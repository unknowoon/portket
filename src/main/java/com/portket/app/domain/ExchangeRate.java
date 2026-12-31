package com.portket.app.domain;

import jakarta.persistence.*;
import lombok.AccessLevel;
import lombok.AllArgsConstructor;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.experimental.SuperBuilder;

import java.math.BigDecimal;
import java.time.LocalDate;

@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@AllArgsConstructor
@SuperBuilder
@Entity
// (currency_pair, rate_date) 조합은 유일해야 한다.
// ddl-auto: none 이므로 이 어노테이션은 실제 DB 제약을 만들지 않는다.
// DB-level UNIQUE 제약은 Flyway 기본 스키마에 포함한다.
@Table(
    name = "exchange_rates",
    uniqueConstraints = @UniqueConstraint(
        name = "uq_exchange_rate_pair_date",
        columnNames = {"currency_pair", "rate_date"}
    )
)
public class ExchangeRate extends BaseEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(length = 10, nullable = false)
    private String currencyPair;

    @Column(name = "rate_date", nullable = false)
    private LocalDate rateDate;

    @Column(precision = 10, scale=4)
    private BigDecimal open;

    @Column(precision = 10, scale=4)
    private BigDecimal high;

    @Column(precision = 10, scale=4)
    private BigDecimal low;

    @Column(precision = 10, scale=4)
    private BigDecimal close;

    @Column
    private Long volume;

    @Column(precision = 10, scale=4)
    private BigDecimal adjClose;

    public void updateClose(BigDecimal newClose) {
        if (newClose != null) this.close = newClose;
    }
}
