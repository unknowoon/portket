package com.portket.app.domain;

import com.portket.app.constant.AssetClass;
import com.portket.app.constant.Currency;
import com.portket.app.constant.Region;
import com.portket.app.constant.Sector;
import jakarta.persistence.*;
import lombok.AccessLevel;
import lombok.AllArgsConstructor;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.experimental.SuperBuilder;

import java.math.BigDecimal;

@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@AllArgsConstructor
@SuperBuilder
@Entity
@Table(
    name = "instruments",
    uniqueConstraints = @UniqueConstraint(
        name = "uk_instruments_market_ticker",
        columnNames = {"market", "ticker"}
    )
)
public class Instrument extends BaseEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(length = 100, nullable = false)
    private String name;

    @Column(length = 20, nullable = false)
    private String ticker;

    @Column(length = 50, nullable = false)
    private String country;

    @Column(length = 20, nullable = false)
    private String market;

    @Column(length = 3, nullable = false)
    @Enumerated(EnumType.STRING)
    private Currency currency;

    @Column(precision = 10, scale = 2)
    private BigDecimal currentPrice;

    @Column(name = "asset_class", length = 20, nullable = false)
    @Enumerated(EnumType.STRING)
    private AssetClass assetClass;

    @Column(length = 30)
    @Enumerated(EnumType.STRING)
    private Sector sector;

    @Column(length = 10)
    @Enumerated(EnumType.STRING)
    private Region region;

    public void updateCurrentPrice(BigDecimal newPrice) {
        this.currentPrice = newPrice;
    }

    public void updateClassification(AssetClass assetClass, Sector sector, Region region) {
        if (assetClass == null) throw new IllegalArgumentException("assetClass must not be null");
        this.assetClass = assetClass;
        this.sector = sector;
        this.region = region;
    }
}
