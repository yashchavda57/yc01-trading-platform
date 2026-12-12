package com.chavd.yc01.orderservice.client;

import com.chavd.yc01.common.dto.event.OrderSide;
import com.chavd.yc01.common.exception.RiskRejectedException;
import com.chavd.yc01.orderservice.dto.PlaceOrderRequest;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.cloud.client.circuitbreaker.CircuitBreakerFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

import java.math.BigDecimal;
import java.util.UUID;

/**
 * order-service's one synchronous outbound call: the pretrade risk check,
 * which MUST happen before the Order + OutboxEvent transaction (see
 * OrderService.placeOrder) -- this is what actually closes the "no pretrade
 * check" gap wallet-service and portfolio-service both documented as a known
 * limitation. Wrapped in a Resilience4j circuit breaker, same pattern as
 * risk-service's own call to portfolio-service.
 *
 * Fails CLOSED, deliberately: if risk-service is unreachable, this throws
 * RiskRejectedException rather than silently approving. A risk check that
 * gets bypassed the moment the risk service itself is down defeats the
 * entire point of having one -- the same reasoning PortfolioClient documents
 * on the other side of this same call chain.
 */
@Slf4j
@Component
public class RiskClient {

    private final RestClient restClient;
    private final CircuitBreakerFactory<?, ?> circuitBreakerFactory;

    public RiskClient(@Value("${order.risk-service.base-url:http://localhost:8086}") String baseUrl,
                       CircuitBreakerFactory<?, ?> circuitBreakerFactory) {
        this.restClient = RestClient.create(baseUrl);
        this.circuitBreakerFactory = circuitBreakerFactory;
    }

    /** @throws RiskRejectedException if the order fails any pretrade check, or if risk-service can't be reached at all. */
    public void checkOrFail(PlaceOrderRequest request) {
        RiskCheckRequestBody requestBody = new RiskCheckRequestBody(
                request.userId(), request.symbol(), request.side(), request.quantity(), request.price());

        RiskCheckOutcome outcome = circuitBreakerFactory.create("riskService").run(
                () -> fetchOutcome(requestBody),
                throwable -> {
                    log.warn("Call to risk-service failed for order (user {} symbol {}) -- failing closed, rejecting the order",
                            request.userId(), request.symbol(), throwable);
                    throw new RiskRejectedException("Unable to complete pretrade risk check: risk-service unavailable", throwable);
                });

        if (!outcome.approved()) {
            throw new RiskRejectedException(outcome.reason());
        }
    }

    private RiskCheckOutcome fetchOutcome(RiskCheckRequestBody requestBody) {
        RiskApiResponse response = restClient.post()
                .uri("/api/v1/risk/check")
                .body(requestBody)
                .retrieve()
                .body(RiskApiResponse.class);

        if (response == null || response.data() == null) {
            throw new IllegalStateException("risk-service returned an empty response");
        }
        return response.data();
    }

    // Mirrors risk-service's own RiskCheckRequest/RiskCheckResponse DTOs and
    // ApiResponse envelope exactly -- kept local rather than shared via
    // common-dto, since risk-service's /check contract is deliberately this
    // service's own HTTP API, not a Kafka event contract every service needs.
    private record RiskCheckRequestBody(UUID userId, String symbol, OrderSide side, long quantity, BigDecimal price) {
    }

    private record RiskCheckOutcome(boolean approved, String reason) {
    }

    private record RiskApiResponse(RiskCheckOutcome data, boolean success, String message) {
    }
}
