package com.chavd.yc01.riskservice.controller;

import com.chavd.yc01.common.dto.ApiResponse;
import com.chavd.yc01.riskservice.dto.RiskCheckRequest;
import com.chavd.yc01.riskservice.dto.RiskCheckResponse;
import com.chavd.yc01.riskservice.service.HaltService;
import com.chavd.yc01.riskservice.service.RiskCheckService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1/risk")
@RequiredArgsConstructor
public class RiskController {

    private final RiskCheckService riskCheckService;
    private final HaltService haltService;

    /** Called synchronously by order-service, before it writes the order, with a circuit breaker on that side. */
    @PostMapping("/check")
    public ApiResponse<RiskCheckResponse> check(@Valid @RequestBody RiskCheckRequest request) {
        return ApiResponse.ok(riskCheckService.check(request));
    }

    /**
     * Manual resume -- there's no automatic un-halt (see SymbolHaltState's
     * javadoc). An admin/ops action in a real system; unauthenticated here,
     * same as every other endpoint in this project (auth is user-service's
     * concern, enforced at the gateway in the target state, not yet routed
     * through it today).
     */
    @PostMapping("/halts/{symbol}/resume")
    public ApiResponse<Void> resumeHalt(@PathVariable String symbol) {
        haltService.resume(symbol);
        return ApiResponse.ok(null);
    }
}
