package com.portket.app.domain;

import jakarta.persistence.*;
import lombok.AccessLevel;
import lombok.AllArgsConstructor;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import lombok.experimental.SuperBuilder;

import java.math.BigDecimal;
import java.time.LocalDate;

@Getter
@Setter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@AllArgsConstructor
@SuperBuilder
@Entity
@Table(
        name = "price_history",
        uniqueConstraints = @UniqueConstraint(
                name = "uk_price_history_instrument_date",
                columnNames = {"instrument_id", "price_date"}
        )
)
public class PriceHistory extends BaseEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "instrument_id", nullable = false)
    private Instrument instrument;

    @Column(name = "price_date", nullable = false)
    private LocalDate priceDate;

    @Column(precision = 14, scale = 4, nullable = false)
    private BigDecimal close;

    @Column(precision = 14, scale = 4)
    private BigDecimal open;

    @Column(precision = 14, scale = 4)
    private BigDecimal high;

    @Column(precision = 14, scale = 4)
    private BigDecimal low;

    private Long volume;

    public void updateClose(BigDecimal newClose) {
        if (newClose != null) this.close = newClose;
    }
}
