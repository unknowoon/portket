package com.portket.app.dto;

import com.portket.app.constant.AssetClass;
import com.portket.app.constant.Region;
import com.portket.app.constant.Sector;
import com.portket.app.dto.http.PaginatedRequest;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;

@Getter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class InstrumentListInqInput extends PaginatedRequest {

    private String country;
    private String market;
    private AssetClass assetClass;
    private Sector sector;
    private Region region;
}
