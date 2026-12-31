package com.portket.app.dto;

import com.portket.app.constant.AssetClass;
import com.portket.app.constant.Region;
import com.portket.app.constant.Sector;
import lombok.*;

import java.math.BigDecimal;

@Getter
@NoArgsConstructor
@AllArgsConstructor
@Builder
@ToString
public class InstrumentOutput {

    private Long id;
    private String name;
    private String ticker;
    private String country;
    private String market;
    private String currency;
    private BigDecimal currentPrice;
    private AssetClass assetClass;
    private Sector sector;
    private Region region;
}
