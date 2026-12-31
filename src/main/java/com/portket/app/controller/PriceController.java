package com.portket.app.controller;

import com.portket.app.dto.PriceBackfillResult;
import com.portket.app.dto.PriceUpdateResult;
import com.portket.app.dto.record.PriceBatchOutput;
import com.portket.app.dto.record.PriceOutput;
import com.portket.app.dto.record.PriceStatusOutput;
import com.portket.app.service.PriceBackfillService;
import com.portket.app.service.PriceService;
import com.portket.app.service.PriceStatusService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;

@Slf4j
@RestController
@RequestMapping("/api/prices")
@RequiredArgsConstructor
@Tag(name = "가격 정보", description = "실시간 가격 정보 조회 및 관리")
public class PriceController {

    private final PriceService priceService;
    private final PriceBackfillService priceBackfillService;
    private final PriceStatusService priceStatusService;

    @Operation(summary = "단일 심볼 가격 조회", description = "지정된 심볼의 현재 가격을 조회합니다.")
    @GetMapping("/{symbol}")
    public ResponseEntity<PriceOutput> getPrice(
            @Parameter(description = "조회할 심볼 (예: AAPL, UPBIT:KRW-BTC)", example = "AAPL")
            @PathVariable String symbol) {
        BigDecimal price = priceService.getPrice(symbol);
        return ResponseEntity.ok(new PriceOutput(symbol, price, System.currentTimeMillis()));
    }

    @Operation(summary = "여러 심볼 가격 일괄 조회", description = "여러 심볼의 현재 가격을 한번에 조회합니다.")
    @PostMapping("/batch")
    public ResponseEntity<PriceBatchOutput> getPrices(
            @Parameter(description = "조회할 심볼 목록")
            @RequestBody List<String> symbols) {
        Map<String, BigDecimal> prices = priceService.getPrices(symbols);
        return ResponseEntity.ok(new PriceBatchOutput(
                prices, System.currentTimeMillis(), symbols.size(), prices.size()));
    }

    @Operation(summary = "모든 Instrument 가격 업데이트", description = "등록된 모든 투자상품의 가격을 업데이트합니다.")
    @PostMapping("/update/all")
    public ResponseEntity<PriceUpdateResult> updateAllPrices() {
        log.info("Manual price update requested for all instruments");
        PriceUpdateResult result = priceService.updateAllPrices();
        return ResponseEntity.ok(result);
    }

    @Operation(summary = "특정 Instrument들 가격 업데이트", description = "지정된 투자상품들의 가격을 업데이트합니다.")
    @PostMapping("/update")
    public ResponseEntity<PriceUpdateResult> updatePrices(
            @Parameter(description = "업데이트할 Instrument ID 목록")
            @RequestBody List<Long> instrumentIds) {
        log.info("Price update requested");
        PriceUpdateResult result = priceService.updatePrices(instrumentIds);
        return ResponseEntity.ok(result);
    }

    @Operation(summary = "미국 과거 종가 백필",
            description = "미국(NASDAQ/NYSE/AMEX) 종목의 과거 1년 일별 종가를 결측 날짜에 한해 멱등 적재합니다. "
                    + "기본 동작(fullScan=true)은 전 US 종목을 1회 완전 대사해 산재 결측까지 자동으로 채웁니다. "
                    + "저커버리지 우선 배치 재개형은 fullScan=false 로 옵트인하며 이때 max 로 배치 상한을 둡니다. "
                    + "이미 실행 중이면 409.")
    @PostMapping("/backfill")
    public ResponseEntity<PriceBackfillResult> backfill(
            @Parameter(description = "기본 true — 전 US 종목 완전 대사(산재 결측까지, max 무시). "
                    + "false 면 커버리지 낮은 순 상위 max 건만 처리하는 배치 재개형")
            @RequestParam(defaultValue = "true") boolean fullScan,
            @Parameter(description = "fullScan=false 일 때 한 번에 처리할 배치 상한")
            @RequestParam(defaultValue = "50") int max) {
        log.info("Price history requested");
        PriceBackfillResult result = priceBackfillService.backfillUsHistory(fullScan, max);
        if (result.isAlreadyRunning()) {
            return ResponseEntity.status(HttpStatus.CONFLICT).body(result);
        }
        return ResponseEntity.ok(result);
    }

    @Operation(summary = "지정 종목 과거 종가 백필",
            description = "지정한 instrument id 목록의 과거 1년 일별 종가를 백필합니다. 비-US 종목은 백필하지 않고 "
                    + "coverage 에 비-US 사유로 제외 기록됩니다. 이미 실행 중이면 409.")
    @PostMapping("/backfill/instruments")
    public ResponseEntity<PriceBackfillResult> backfillInstruments(
            @Parameter(description = "백필할 Instrument ID 목록")
            @RequestBody List<Long> instrumentIds) {
        log.info("Price history requested");
        PriceBackfillResult result = priceBackfillService.backfillUsHistory(instrumentIds);
        if (result.isAlreadyRunning()) {
            return ResponseEntity.status(HttpStatus.CONFLICT).body(result);
        }
        return ResponseEntity.ok(result);
    }

    @Operation(summary = "저장된 종가 기준일 확인", description = "실제 저장된 종가의 최근 날짜를 반환합니다. 전체 시세 피드의 정상 여부를 뜻하지 않습니다.")
    @GetMapping("/status")
    public ResponseEntity<PriceStatusOutput> getStatus() {
        return ResponseEntity.ok(priceStatusService.getStatus());
    }
}
