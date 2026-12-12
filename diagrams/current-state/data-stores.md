# Current-State Data Store Ownership

All infrastructure runs via `infrastructure/docker-compose.yml` on a single
host — no clustering, no read replicas, no sharding yet (all target-state
concerns, see `../target-state/data-stores.md`).

```mermaid
flowchart LR
    subgraph PgContainer["trading-postgres container (one Postgres instance, 6 databases)"]
        UsersDB[("trading_users")]
        OrdersDB[("trading_orders")]
        MatchingDB[("trading_matching_engine<br/>(order_book_snapshots table)")]
        WalletsDB[("trading_wallets<br/>(wallets, fund_holds, ledger_entries)")]
        PortfoliosDB[("trading_portfolios<br/>(holdings, realized_pnl_entries)")]
        RiskDB[("trading_risk<br/>(symbol_halt_state)<br/>not yet live-verified")]
    end

    subgraph TsContainer["trading-timescaledb container"]
        MarketDataDB[("trading_market_data<br/>ticks hypertable + candles_1m/5m/1h/1d")]
    end

    subgraph RedisContainer["trading-redis container (one instance, key-prefixed)"]
        Sessions[("refresh tokens<br/>(user-service)")]
        PriceCache[("price:{symbol}, 5s TTL<br/>(market-data-service, read by wallet-service<br/>for MARKET order estimates)")]
        Idempotency[("idempotency:order:{key}, 24h TTL<br/>(order-service)")]
        HoldingsCache[("portfolio:holdings:{userId}, 5min TTL<br/>(portfolio-service L2)")]
    end

    User["user-service"] --> UsersDB
    User --> Sessions
    Order["order-service"] --> OrdersDB
    Order --> Idempotency
    Matching["matching-engine"] --> MatchingDB
    MarketData["market-data-service"] --> MarketDataDB
    MarketData --> PriceCache
    Wallet["wallet-service"] --> WalletsDB
    Wallet -. reads .-> PriceCache
    Portfolio["portfolio-service"] --> PortfoliosDB
    Portfolio --> HoldingsCache
    Portfolio -. reads .-> PriceCache
    Risk["risk-service"] --> RiskDB
```

## Notes

- **One Postgres container, six databases** (`trading_users`,
  `trading_orders`, `trading_matching_engine`, `trading_wallets`,
  `trading_portfolios`, `trading_risk`) — each service still owns its own
  database exclusively (no cross-database queries), just sharing one
  physical container for local-dev simplicity. `infrastructure/postgres-init/`
  has the init scripts that create each additional database on a fresh volume.
- **risk-service's Postgres is written to from a Kafka Streams topology, not
  a request handler** — `PriceHaltTopology`'s `.foreach()` calls a plain JPA
  repository as a side effect when a window breaches the halt threshold. Not
  yet live-verified — see Step 19's journal entry.
- **portfolio-service is the second cross-service Redis *read*** (after
  wallet-service) — it reads `price:{symbol}` to compute unrealized P&L, the
  same key market-data-service writes and wallet-service already reads. It
  also *writes* its own `portfolio:holdings:{userId}` key, which no other
  service reads — that one's purely this service's own L2 cache, not a
  shared contract. Verified live, including confirming the key is actually
  populated in Redis itself, not just served from the JVM's local Caffeine
  cache — see Step 18's journal entry.
- **wallet-service is the first cross-service Redis *read*** (not just a
  same-service cache) — it reads market-data-service's `price:{symbol}` key
  to estimate the freeze amount for a MARKET order that has no limit price on
  the event itself. This is a deliberate, narrow coupling (one key, read-only)
  rather than a service boundary violation; worth naming if asked about
  service coupling in an interview.
- **One Redis instance, key-namespaced per service** (`price:`, `idempotency:order:`,
  plus user-service's refresh-token keys) rather than separate Redis
  containers per service — again a local-dev simplification, not a
  target-state pattern.
- **matching-engine's snapshot table** (`order_book_snapshots`) doesn't exist
  in the target-state data-store table at all — it's specific to the
  recovery mechanism described in CLAUDE.md's matching-engine section
  ("periodic order-book snapshot persisted to DB for recovery"), not a
  business data store.
- No Elasticsearch yet (report-service, Phase 4, not built).
