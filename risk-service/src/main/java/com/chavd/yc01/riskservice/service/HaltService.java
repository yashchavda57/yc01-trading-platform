package com.chavd.yc01.riskservice.service;

import com.chavd.yc01.riskservice.entity.SymbolHaltState;
import com.chavd.yc01.riskservice.repository.SymbolHaltStateRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

/**
 * The write side the Kafka Streams topology calls into. Kept as a plain
 * Spring-managed bean (not Streams-internal state) so it can also be called
 * from RiskController's admin resume endpoint -- one place owns writes to
 * symbol_halt_state, whether the trigger is a detected price move or a human
 * clearing it.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class HaltService {

    private final SymbolHaltStateRepository symbolHaltStateRepository;

    @Transactional
    public void haltIfNotAlready(String symbol, BigDecimal deviationPercent) {
        SymbolHaltState state = symbolHaltStateRepository.findBySymbol(symbol)
                .orElseGet(() -> SymbolHaltState.builder()
                        .id(UUID.randomUUID())
                        .symbol(symbol)
                        .halted(false)
                        .build());

        if (state.isHalted()) {
            return; // already halted; nothing new to record
        }

        state.setHalted(true);
        state.setHaltedAt(Instant.now());
        state.setHaltReason("Price moved " + deviationPercent.setScale(2, java.math.RoundingMode.HALF_UP) +
                "% within a 5-minute window");
        symbolHaltStateRepository.save(state);

        log.warn("HALTED {}: {}", symbol, state.getHaltReason());
    }

    @Transactional
    public void resume(String symbol) {
        symbolHaltStateRepository.findBySymbol(symbol).ifPresent(state -> {
            state.setHalted(false);
            state.setHaltReason(null);
            symbolHaltStateRepository.save(state);
            log.info("Resumed trading for {}", symbol);
        });
    }
}
