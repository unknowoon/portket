package com.portket.app.controller;

import com.portket.app.dto.*;
import com.portket.app.dto.http.ListResponse;
import com.portket.app.dto.http.PaginatedResponse;
import com.portket.app.service.InstrumentDetailService;
import com.portket.app.service.InstrumentService;
import com.portket.app.service.PriceHistoryService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.time.LocalDate;

@RestController
@RequestMapping("/api/instruments")
@RequiredArgsConstructor
public class InstrumentController {

    private final InstrumentService instrumentService;
    private final InstrumentDetailService instrumentDetailService;
    private final PriceHistoryService priceHistoryService;

    @GetMapping("/{ticker}/my-detail")
    public ResponseEntity<InstrumentDetailOutput> myDetail(@PathVariable String ticker) {
        return ResponseEntity.ok(instrumentDetailService.getMyDetail(ticker));
    }

    @GetMapping("/{ticker}/price-history")
    public ResponseEntity<PriceHistoryOutput> priceHistory(
            @PathVariable String ticker,
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to) {
        return ResponseEntity.ok(priceHistoryService.getHistory(ticker, from, to));
    }

    @GetMapping
    public ResponseEntity<PaginatedResponse<InstrumentListInqOutput>> list(@ModelAttribute InstrumentListInqInput req) {
        return ResponseEntity.ok(instrumentService.list(req));
    }

    @GetMapping("/{ticker}")
    public ResponseEntity<InstrumentOutput> get(@PathVariable String ticker) {
        return ResponseEntity.ok(instrumentService.get(ticker));
    }

    @GetMapping("/search/{name}")
    public ResponseEntity<ListResponse<InstrumentOutput>> search(@PathVariable String name) {
        return ResponseEntity.ok(instrumentService.getLike(name));
    }

    @PutMapping("/{ticker}/classification")
    public ResponseEntity<InstrumentOutput> updateClassification(
            @PathVariable String ticker,
            @Valid @RequestBody InstrumentClassificationInput input) {
        return ResponseEntity.ok(instrumentService.updateClassification(ticker, input));
    }
}
