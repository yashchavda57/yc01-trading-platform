package com.chavd.yc01.riskservice.client;

import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.cloud.client.circuitbreaker.CircuitBreakerFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * risk-service's one synchronous outbound call: a position-size check needs
 * the user's REAL current holding, which only portfolio-service has. Wrapped
 * in a Resilience4j circuit breaker (Spring Cloud's CircuitBreakerFactory
 * abstraction, same pattern CLAUDE.md names for the gateway and
 * order-service) -- the first synchronous inter-service HTTP call in this
 * project; everything before this was Kafka.
 *
 * Deliberately fails CLOSED: if portfolio-service can't be reached, this
 * throws PortfolioUnavailableException rather than quietly treating the
 * position as zero. A risk control that silently approves trades the moment
 * its own data source is unreachable isn't a risk control -- see
 * RiskCheckService for how the caller turns this into a rejection.
 */
@Slf4j
@Component
public class PortfolioClient {

    private final RestClient restClient;
    private final CircuitBreakerFactory<?, ?> circuitBreakerFactory;

    public PortfolioClient(@Value("${risk.portfolio-service.base-url:http://localhost:8085}") String baseUrl,
                            CircuitBreakerFactory<?, ?> circuitBreakerFactory) {
        this.restClient = RestClient.create(baseUrl);
        this.circuitBreakerFactory = circuitBreakerFactory;
    }

    /** @return the quantity currently held of {@code symbol} for {@code userId}, or 0 if the user holds none of it. */
    public long getHeldQuantity(UUID userId, String symbol) {
        return circuitBreakerFactory.create("portfolioService").run(
                () -> fetchHeldQuantity(userId, symbol),
                throwable -> {
                    log.warn("Call to portfolio-service failed for user {} symbol {} -- failing closed on the position-size check",
                            userId, symbol, throwable);
                    throw new PortfolioUnavailableException("Unable to verify current position: portfolio-service unavailable", throwable);
                });
    }

    @SuppressWarnings("unchecked")
    private long fetchHeldQuantity(UUID userId, String symbol) {
        Map<String, Object> body = restClient.get()
                .uri("/api/v1/portfolios/{userId}/holdings", userId)
                .retrieve()
                .body(Map.class);

        if (body == null || !(body.get("data") instanceof List<?> holdings)) {
            return 0L;
        }

        return holdings.stream()
                .filter(h -> h instanceof Map)
                .map(h -> (Map<String, Object>) h)
                .filter(h -> symbol.equals(h.get("symbol")))
                .map(h -> h.get("quantity"))
                .map(q -> new BigDecimal(q.toString()).longValueExact())
                .findFirst()
                .orElse(0L);
    }

    public static class PortfolioUnavailableException extends RuntimeException {
        public PortfolioUnavailableException(String message, Throwable cause) {
            super(message, cause);
        }
    }
}
