CREATE TABLE symbol_halt_state (
    id          UUID PRIMARY KEY,
    symbol      VARCHAR(16)  NOT NULL,
    halted      BOOLEAN      NOT NULL DEFAULT false,
    halted_at   TIMESTAMPTZ,
    halt_reason VARCHAR(256),
    updated_at  TIMESTAMPTZ  NOT NULL DEFAULT now()
);

-- One row per symbol ever seen on market.ticks; HaltService upserts into it.
CREATE UNIQUE INDEX uq_symbol_halt_state_symbol ON symbol_halt_state (symbol);
