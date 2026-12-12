package com.chavd.yc01.riskservice.config;

import org.apache.kafka.clients.consumer.ConsumerConfig;
import org.apache.kafka.common.serialization.Serdes;
import org.apache.kafka.streams.StreamsConfig;
import org.apache.kafka.streams.errors.LogAndContinueExceptionHandler;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.kafka.annotation.EnableKafkaStreams;
import org.springframework.kafka.annotation.KafkaStreamsDefaultConfiguration;
import org.springframework.kafka.config.KafkaStreamsConfiguration;

import java.util.HashMap;
import java.util.Map;

/**
 * This is genuinely Kafka Streams, not a plain @KafkaListener consumer like
 * every other service's Kafka code in this project -- see
 * PriceHaltTopology for why that distinction matters for the >10%-in-5-min
 * halt check (a stateful windowed aggregation, not a per-message reaction).
 *
 * AUTO_OFFSET_RESET_CONFIG is explicitly "latest", not Kafka Streams'
 * own default ("earliest"). Found live: a brand-new consumer group id
 * (APPLICATION_ID_CONFIG) on a topic that already has a long production
 * history replays that ENTIRE backlog through the windowed aggregation on
 * first startup -- which, the first time this ran, halted four symbols
 * within the same millisecond based on volatility from sessions days
 * earlier, not anything happening now. A real-time halt feed should only
 * ever react to the live present.
 *
 * DESERIALIZATION_EXCEPTION_HANDLER_CLASS_CONFIG is LogAndContinueExceptionHandler,
 * not Kafka Streams' own default (LogAndFailExceptionHandler). Found live: one
 * malformed message on market.ticks crashed the ENTIRE stream thread -- the halt
 * topology died silently while /actuator/health and every REST endpoint stayed
 * green, so order-service kept trusting a risk-service whose core detection
 * logic was actually dead. Every @KafkaListener consumer elsewhere in this
 * project already wraps its deserializer in ErrorHandlingDeserializer for
 * exactly this "one poison pill shouldn't kill the whole consumer" reason;
 * this is that same protection for the one Streams app in the project.
 */
@Configuration
@EnableKafkaStreams
public class KafkaStreamsConfig {

    @Value("${spring.kafka.bootstrap-servers}")
    private String bootstrapServers;

    @Bean(name = KafkaStreamsDefaultConfiguration.DEFAULT_STREAMS_CONFIG_BEAN_NAME)
    public KafkaStreamsConfiguration kafkaStreamsConfiguration() {
        Map<String, Object> props = new HashMap<>();
        props.put(StreamsConfig.APPLICATION_ID_CONFIG, "risk-service-price-halt");
        props.put(StreamsConfig.BOOTSTRAP_SERVERS_CONFIG, bootstrapServers);
        props.put(StreamsConfig.DEFAULT_KEY_SERDE_CLASS_CONFIG, Serdes.String().getClass().getName());
        props.put(StreamsConfig.DEFAULT_VALUE_SERDE_CLASS_CONFIG, Serdes.String().getClass().getName());
        // AUTO_OFFSET_RESET_CONFIG lives on the plain consumer, not StreamsConfig
        // itself in this Kafka version -- set it on the main consumer specifically.
        props.put(StreamsConfig.mainConsumerPrefix(ConsumerConfig.AUTO_OFFSET_RESET_CONFIG), "latest");
        props.put(StreamsConfig.DESERIALIZATION_EXCEPTION_HANDLER_CLASS_CONFIG, LogAndContinueExceptionHandler.class);
        return new KafkaStreamsConfiguration(props);
    }
}
