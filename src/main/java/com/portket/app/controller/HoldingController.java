package com.portket.app.controller;

import com.portket.app.dto.AllocationAxis;
import com.portket.app.dto.HoldingAllocationOutput;
import com.portket.app.dto.HoldingListInqOutput;
import com.portket.app.dto.http.DataResponse;
import com.portket.app.service.HoldingAllocationService;
import com.portket.app.service.HoldingService;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/holdings")
@RequiredArgsConstructor
public class HoldingController {

    private final HoldingService holdingService;
    private final HoldingAllocationService holdingAllocationService;

    @GetMapping("/allocation")
    public ResponseEntity<HoldingAllocationOutput> allocation(
            @RequestParam(name = "axis", defaultValue = "ASSET_CLASS") AllocationAxis axis) {
        return ResponseEntity.ok(holdingAllocationService.getAllocation(axis));
    }

    @GetMapping("/{name}")
    public ResponseEntity<DataResponse<HoldingListInqOutput>> list(@PathVariable String name) {
        return ResponseEntity.ok(holdingService.list(name).toResponse());
    }
}
