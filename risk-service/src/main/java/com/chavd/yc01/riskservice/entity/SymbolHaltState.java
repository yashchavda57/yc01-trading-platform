package com.chavd.yc01.riskservice.entity;

import jakarta.persistence.*;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.Instant;
import java.util.UUID;

/**
 * One row per symbol ever seen on market.ticks. halted flips to true when
 * PriceHaltTopology's tumbling window detects a >10% price move within it;
 * it only ever flips back to false via the admin resume endpoint
 * (RiskController) -- there's no automatic un-halt. A halt that no one can
 * ever lift would make the feature useless, but auto-resuming once the
 * window "looks calm again" is a real market-structure design question
 * (how calm, for how long) this project doesn't need to solve; a manual
 * resume is the honest, simple alternative.
 */
@Entity
@Table(name = "symbol_halt_state")
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class SymbolHaltState {

    @Id
    private UUID id;

    @Column(nullable = false, unique = true)
    private String symbol;

    @Column(nullable = false)
    private boolean halted;

    @Column(name = "halted_at")
    private Instant haltedAt;

    @Column(name = "halt_reason")
    private String haltReason;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    @PrePersist
    @PreUpdate
    protected void onSave() {
        updatedAt = Instant.now();
    }
}
