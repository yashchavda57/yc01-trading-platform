package com.chavd.yc01.riskservice.dto;

import com.chavd.yc01.common.dto.event.OrderSide;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;

import java.math.BigDecimal;
import java.util.UUID;

/**
 * price is nullable -- MARKET orders carry no price at placement time (same
 * contract as order-service's own PlaceOrderRequest). RiskCheckService skips
 * the order-value-cap check (which needs a price) when it's null, but still
 * enforces the halt check and the quantity-based position-size check, since
 * neither of those needs a price.
 */
public record RiskCheckRequest(
        @NotNull UUID userId,
        @NotNull String symbol,
        @NotNull OrderSide side,
        @Positive long quantity,
        BigDecimal price
) {
}
