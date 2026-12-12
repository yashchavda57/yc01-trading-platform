package com.chavd.yc01.riskservice.streams;

import java.math.BigDecimal;
import java.math.RoundingMode;

/**
 * The Kafka Streams aggregate for one (symbol, 5-minute tumbling window):
 * the lowest and highest tick price seen in it so far. Pure data + pure
 * arithmetic, no Kafka/Spring types, so deviationPercent() is unit-testable
 * without a topology -- same reasoning as HoldingMath in portfolio-service.
 */
public record PriceRange(BigDecimal min, BigDecimal max) {

    public static PriceRange empty() {
        return new PriceRange(null, null);
    }

    public PriceRange withPrice(BigDecimal price) {
        BigDecimal newMin = (min == null || price.compareTo(min) < 0) ? price : min;
        BigDecimal newMax = (max == null || price.compareTo(max) > 0) ? price : max;
        return new PriceRange(newMin, newMax);
    }

    /** (max - min) / min * 100. Zero if there's fewer than two distinct prices seen yet (min == max, or either is null). */
    public BigDecimal deviationPercent() {
        if (min == null || max == null || min.compareTo(BigDecimal.ZERO) == 0) {
            return BigDecimal.ZERO;
        }
        return max.subtract(min)
                .divide(min, 8, RoundingMode.HALF_UP)
                .multiply(BigDecimal.valueOf(100));
    }
}
