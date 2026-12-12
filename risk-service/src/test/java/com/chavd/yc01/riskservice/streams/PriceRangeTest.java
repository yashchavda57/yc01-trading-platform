package com.chavd.yc01.riskservice.streams;

import org.junit.jupiter.api.Test;

import java.math.BigDecimal;

import static org.junit.jupiter.api.Assertions.assertEquals;

class PriceRangeTest {

    @Test
    void emptyRange_deviationIsZero() {
        assertEquals(0, PriceRange.empty().deviationPercent().compareTo(BigDecimal.ZERO));
    }

    @Test
    void singlePrice_deviationIsZero() {
        PriceRange range = PriceRange.empty().withPrice(new BigDecimal("100.00"));

        assertEquals(0, range.deviationPercent().compareTo(BigDecimal.ZERO));
    }

    @Test
    void tenPercentMove_deviationIsExactlyTenPercent() {
        PriceRange range = PriceRange.empty()
                .withPrice(new BigDecimal("100.00"))
                .withPrice(new BigDecimal("110.00"));

        assertEquals(0, range.deviationPercent().compareTo(new BigDecimal("10.00000000")));
    }

    @Test
    void priceDropsThenRises_rangeTracksBothExtremes() {
        // 100 -> 90 (a dip) -> 115 (a later spike): range is [90, 115], not just first-vs-last.
        PriceRange range = PriceRange.empty()
                .withPrice(new BigDecimal("100.00"))
                .withPrice(new BigDecimal("90.00"))
                .withPrice(new BigDecimal("115.00"));

        // (115 - 90) / 90 = 0.27777778 (HALF_UP at 8 places), * 100 = 27.77777800
        assertEquals(0, range.deviationPercent().compareTo(new BigDecimal("27.77777800")));
    }

    @Test
    void pricesOutOfOrder_minAndMaxStillCorrect() {
        PriceRange range = PriceRange.empty()
                .withPrice(new BigDecimal("105.00"))
                .withPrice(new BigDecimal("95.00"))
                .withPrice(new BigDecimal("100.00"));

        assertEquals(0, range.min().compareTo(new BigDecimal("95.00")));
        assertEquals(0, range.max().compareTo(new BigDecimal("105.00")));
    }
}
