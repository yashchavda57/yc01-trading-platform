# Current-State Order Lifecycle (Sequence)

The actual path a `POST /api/v1/orders` request takes today, verified live in
Steps 15–19 (each step's journal entry records the real commands run and
their output). Compare with `../target-state/order-lifecycle-sequence.md`:
notifications and the `order.updated` fill/cancel feedback loop don't exist
yet.

```mermaid
sequenceDiagram
    actor U as User (curl, no gateway route yet)
    participant OS as order-service :8083
    participant RS as risk-service :8086
    participant PS as portfolio-service :8085
    participant Redis as Redis (idempotency)
    participant DB as Postgres: trading_orders
    participant Poller as OutboxPollerService
    participant K as Kafka
    participant ME as matching-engine
    participant MEDB as Postgres: trading_matching_engine
    participant WS as wallet-service

    U->>OS: POST /orders (Idempotency-Key)
    OS->>Redis: check idempotency:order:{key}
    Redis-->>OS: miss
    OS->>RS: POST /risk/check (circuit breaker, 2s timeout)
    RS->>RS: order-value cap, then halted-symbol check
    opt BUY
        RS->>PS: GET /portfolios/{userId}/holdings (circuit breaker)
        PS-->>RS: current quantity
    end
    alt rejected, or risk/portfolio unreachable (fail-closed)
        RS-->>OS: approved=false
        OS-->>U: 403 + reason (no order/outbox rows written)
    else approved
        RS-->>OS: approved=true
        OS->>DB: INSERT order (PENDING->PLACED) + outbox_event (1 tx)
        OS->>Redis: remember(key, orderId)
        OS-->>U: 201 PLACED
    end

    loop every 2s
        Poller->>DB: SELECT unpublished outbox rows
        Poller->>K: send(order.placed, key=symbol)
        K-->>Poller: ack
        Poller->>DB: mark published=true
    end

    K->>WS: order.placed (BUY: freeze funds)
    K->>ME: order.placed
    ME->>ME: OrderBook.match() (price-time priority)
    alt crosses an existing resting order
        ME->>K: trade.executed (key=buyUserId)
        K->>WS: trade.executed (settle: double-entry ledger)
        K->>PS: trade.executed (holdings + realized P&L)
    else no cross
        ME->>ME: rest on the book (own side)
    end

    loop every 30s
        ME->>MEDB: snapshot all resting orders per symbol
    end
```

## What was actually verified (not just implemented)

1. Idempotent replay — repeating the identical request with the same
   `Idempotency-Key` returns the same order, confirmed no duplicate row.
2. Kafka-down resilience — order + outbox row both commit even with
   `trading_kafka` stopped; poller catches up once it's back.
3. Two crossing orders published straight to Kafka (bypassing order-service)
   produced exactly one `trade.executed` with correct quantity/price/user ids.
4. Snapshot round-trip — restarting matching-engine after it had snapshotted
   correctly restored the order book state ("Restored 1 order book(s) from
   snapshot" in the actual log).
5. `trade.executed` settles idempotently in both wallet-service and
   portfolio-service (Steps 17–18).
6. Pretrade risk gate (Step 19) — normal orders approved; value-cap,
   halted-symbol and position-limit breaches rejected with 403 and no rows
   written; with risk-service or portfolio-service stopped, orders are
   rejected (fail-closed) and approvals resume after recovery.

## Gaps vs. target-state

- No `api-gateway` route to `order-service` yet — tested directly against
  port 8083.
- No `order.updated` published on fill — order-service's own DB row shows
  `PLACED`, not `FILLED`, since nothing currently tells it the order matched.
- No notification on fill/reject — notification-service is the next step.
