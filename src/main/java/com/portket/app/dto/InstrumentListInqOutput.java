package com.portket.app.dto;

import com.portket.app.constant.AssetClass;
import com.portket.app.constant.Region;
import com.portket.app.constant.Sector;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.math.BigDecimal;

@Getter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class InstrumentListInqOutput {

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
