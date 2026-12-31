package com.portket.app.dto;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.time.LocalDateTime;
import java.util.List;

@Getter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class PriceUpdateResult {
    
    private int totalCount;
    private int successCount;
    private int failedCount;
    private LocalDateTime updateTime;
    private List<String> failedSymbols;
    private List<String> errors;
    
    public boolean isSuccess() {
        return failedCount == 0;
    }
    
    public double getSuccessRate() {
        return totalCount > 0 ? (double) successCount / totalCount * 100 : 0;
    }
}