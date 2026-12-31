package com.portket.app.dto;

import com.portket.app.constant.AssetClass;
import com.portket.app.constant.Region;
import com.portket.app.constant.Sector;
import jakarta.validation.constraints.NotNull;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;

@Getter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class InstrumentClassificationInput {

    @NotNull
    private AssetClass assetClass;

    private Sector sector;
    private Region region;
}
