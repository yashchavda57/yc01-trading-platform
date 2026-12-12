package com.chavd.yc01.riskservice.service;

import com.chavd.yc01.common.dto.event.OrderSide;
import com.chavd.yc01.riskservice.client.PortfolioClient;
import com.chavd.yc01.riskservice.dto.RiskCheckRequest;
import com.chavd.yc01.riskservice.dto.RiskCheckResponse;
import com.chavd.yc01.riskservice.entity.SymbolHaltState;
import com.chavd.yc01.riskservice.repository.SymbolHaltStateRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;

/**
 * Three independent checks, in cheapest-first order so an obviously-bad
 * order never pays for the one check (position size) that makes a network
 * call: (1) order value cap, (2) symbol halted, (3) position size. The
 * first rejection wins -- this never runs a check it doesn't need to.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class RiskCheckService {

    private final SymbolHaltStateRepository symbolHaltStateRepository;
    private final PortfolioClient portfolioClient;

    @Value("${risk.order-value-cap:50000}")
    private BigDecimal orderValueCap;

    @Value("${risk.max-position-size:10000}")
    private long maxPositionSize;

    public RiskCheckResponse check(RiskCheckRequest request) {
        RiskCheckResponse valueCapResult = checkOrderValueCap(request);
        if (!valueCapResult.approved()) {
            return valueCapResult;
        }

        RiskCheckResponse haltResult = checkHalted(request);
        if (!haltResult.approved()) {
            return haltResult;
        }

        return checkPositionSize(request);
    }

    private RiskCheckResponse checkOrderValueCap(RiskCheckRequest request) {
        // MARKET orders carry no price at this point (same contract as
        // order-service's own PlaceOrderRequest) -- there's nothing to cap
        // against yet, so this check is skipped for them. A real system
        // would estimate value from the live price cache (the same
        // price:{symbol} key wallet-service already reads for MARKET
        // orders); documented here as a known gap, not silently ignored.
        if (request.price() == null) {
            log.info("Skipping order-value-cap check for a MARKET order (symbol {}, no price available yet)", request.symbol());
            return RiskCheckResponse.approve();
        }

        BigDecimal orderValue = request.price().multiply(BigDecimal.valueOf(request.quantity()));
        if (orderValue.compareTo(orderValueCap) > 0) {
            return RiskCheckResponse.reject(
                    "Order value " + orderValue + " exceeds the cap of " + orderValueCap);
        }
        return RiskCheckResponse.approve();
    }

    private RiskCheckResponse checkHalted(RiskCheckRequest request) {
        return symbolHaltStateRepository.findBySymbol(request.symbol())
                .filter(SymbolHaltState::isHalted)
                .map(state -> RiskCheckResponse.reject(
                        "Trading halted for " + request.symbol() + ": " + state.getHaltReason()))
                .orElse(RiskCheckResponse.approve());
    }

    private RiskCheckResponse checkPositionSize(RiskCheckRequest request) {
        // Only a BUY can push a position over the cap; a SELL only reduces
        // it, so there's nothing to check (and no reason to pay for the
        // portfolio-service call) on the sell side.
        if (request.side() != OrderSide.BUY) {
            return RiskCheckResponse.approve();
        }

        long currentQuantity;
        try {
            currentQuantity = portfolioClient.getHeldQuantity(request.userId(), request.symbol());
        } catch (PortfolioClient.PortfolioUnavailableException e) {
            return RiskCheckResponse.reject(e.getMessage());
        }

        long projectedQuantity = currentQuantity + request.quantity();
        if (projectedQuantity > maxPositionSize) {
            return RiskCheckResponse.reject(
                    "Position limit exceeded for " + request.symbol() + ": current " + currentQuantity +
                            " + order " + request.quantity() + " would exceed max " + maxPositionSize);
        }
        return RiskCheckResponse.approve();
    }
}
