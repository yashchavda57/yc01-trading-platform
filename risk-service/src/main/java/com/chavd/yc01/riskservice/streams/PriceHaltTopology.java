package com.chavd.yc01.riskservice.streams;

import com.chavd.yc01.common.dto.event.MarketTickEvent;
import com.chavd.yc01.riskservice.service.HaltService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.apache.kafka.common.serialization.Serde;
import org.apache.kafka.common.serialization.Serdes;
import org.apache.kafka.common.utils.Bytes;
import org.apache.kafka.streams.StreamsBuilder;
import org.apache.kafka.streams.kstream.Consumed;
import org.apache.kafka.streams.kstream.Grouped;
import org.apache.kafka.streams.kstream.KStream;
import org.apache.kafka.streams.kstream.Materialized;
import org.apache.kafka.streams.kstream.TimeWindows;
import org.apache.kafka.streams.state.WindowStore;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.kafka.support.serializer.JacksonJsonSerde;

import java.math.BigDecimal;
import java.time.Duration;

/**
 * CLAUDE.md's "Kafka Streams tumbling window: halt trading on an instrument
 * if price moves >10% in 5 min." Tracks, per symbol, the lowest and highest
 * tick price seen within each non-overlapping 5-minute window
 * (PriceRange); the moment a window's (max-min)/min exceeds 10%, that
 * symbol is halted. Deliberately windowed-aggregate rather than
 * "compare each tick to the previous one" -- a tumbling window is what
 * makes "within 5 minutes" a well-defined, bounded question instead of an
 * unbounded "ever" comparison.
 *
 * The halt write itself is a side effect inside .foreach() -- calling a
 * plain Spring-managed HaltService bean to persist to Postgres via JPA, not
 * a Streams-native state store. This is a pragmatic choice: the halt needs
 * to be synchronously queryable by RiskCheckService's /check endpoint
 * (another service's request path), and Kafka Streams' own state stores
 * aren't queryable from outside the Streams app without setting up
 * interactive queries -- meaningfully more infrastructure for the same
 * outcome this project doesn't need to build to demonstrate the windowing
 * concept itself.
 */
@Slf4j
@Configuration
@RequiredArgsConstructor
public class PriceHaltTopology {

    private static final String TICKS_TOPIC = "market.ticks";
    private static final Duration WINDOW_SIZE = Duration.ofMinutes(5);
    private static final BigDecimal HALT_THRESHOLD_PERCENT = BigDecimal.valueOf(10);

    private final HaltService haltService;

    @Bean
    public KStream<String, MarketTickEvent> priceHaltStream(StreamsBuilder streamsBuilder) {
        Serde<String> keySerde = Serdes.String();
        Serde<MarketTickEvent> tickSerde = tickSerde();

        KStream<String, MarketTickEvent> ticks = streamsBuilder.stream(
                TICKS_TOPIC, Consumed.with(keySerde, tickSerde));

        ticks.groupByKey(Grouped.with(keySerde, tickSerde))
                .windowedBy(TimeWindows.ofSizeWithNoGrace(WINDOW_SIZE))
                .aggregate(
                        PriceRange::empty,
                        (symbol, tick, range) -> range.withPrice(tick.getPrice()),
                        Materialized.<String, PriceRange, WindowStore<Bytes, byte[]>>as("price-range-store")
                                .withKeySerde(keySerde)
                                .withValueSerde(priceRangeSerde()))
                .toStream()
                .foreach((windowedSymbol, range) -> {
                    BigDecimal deviation = range.deviationPercent();
                    if (deviation.compareTo(HALT_THRESHOLD_PERCENT) > 0) {
                        haltService.haltIfNotAlready(windowedSymbol.key(), deviation);
                    }
                });

        return ticks;
    }

    private Serde<MarketTickEvent> tickSerde() {
        return new JacksonJsonSerde<>(MarketTickEvent.class).noTypeInfo();
    }

    private Serde<PriceRange> priceRangeSerde() {
        return new JacksonJsonSerde<>(PriceRange.class).noTypeInfo();
    }
}
