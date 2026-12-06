# CLAUDE.md

This file provides guidance to Claude Code (claude.ai/code) when working with code in this repository.

## Project layout

This repo contains two independent Spring Boot services under the git root (`ddd-microservices-lab/`):

```
ddd-microservices-lab/
  platform/               # shared infra: MongoDB, Redpanda, monitoring
  README.md
  order-service/          # Spring Boot app, port 8081
  inventory-service/      # Spring Boot app, port 8082  <-- you are here
```

Each service is a self-contained Maven project with its own `pom.xml`. There is no parent POM.

## Tech stack

- Java 25, Spring Boot 4.2, Maven
- Persistence: Spring Data MongoDB (per-service database)
- Messaging: Spring Kafka against Redpanda (Kafka-compatible)
- Lombok used in inventory-service (`@Getter`, etc.)

## Common commands

Run from inside the service directory (e.g. `inventory-service/`):

```bash
mvn spring-boot:run          # start the service
mvn test                     # run all tests
mvn test -Dtest=FooTest      # run a single test class
mvn package -DskipTests      # build jar
```

Infrastructure (run from repo root):

```bash
docker compose -f platform/platform.yml up -d        # start all infra
docker compose -f platform/platform.yml down -v      # stop and wipe volumes (reset)
```

MongoDB: the platform runs one Mongo (`mongo-inventory`, host port 27018) as a single-node replica set, and
`mongo-inventory-init` initialises it on start-up, so there is nothing to run by hand. Each service has its own
database on it: `inventory_db` here, `orders` for order-service. Connect from the host with `directConnection=true`,
because the replica set advertises `mongo-inventory:27017`, which only resolves inside Docker.

Tests need Docker but not the platform: see [Tests](#tests) below.

## Package structure (both services follow the same layout)

```
com.dafywinf.inventory (or .order)
  domain/        # aggregates, value objects, repository interfaces
  app/           # application services, Kafka listeners, outbox publisher
  api/           # REST controllers
  events/        # integration event record definitions (Events.java)
  outbox/        # OutboxMessage document + OutboxRepository
  idempotency/   # ProcessedEvent document + ProcessedEventRepository
```

## Architecture: key patterns

### Outbox pattern
Both services never publish directly to Kafka. Instead:
1. The listener/service saves the aggregate change **and** an `OutboxMessage` (status=`PENDING`) in the same MongoDB operation.
2. `OutboxPublisher` (`@Scheduled(fixedDelay=500)`) polls for `PENDING` messages and sends them via `KafkaTemplate`, then marks them `SENT` or `FAILED`.
3. Kafka key is always `orderId` (the `aggregateId` field on `OutboxMessage`) to preserve per-order ordering.

### Idempotent consumers
Before processing any incoming Kafka event, the listener checks `ProcessedEventRepository.existsById(eventId)`. If already present, the event is skipped. Otherwise it saves the `ProcessedEvent` first, then handles the event.

### Event flow
```
order-service                              inventory-service
POST /orders/{id}/place
  -> Order.place()
  -> OutboxMessage(OrderPlaced) PENDING
  -> OutboxPublisher -> orders.v1
                                           OrdersListener.onOrderPlaced()
                                             -> idempotency check
                                             -> StockItem.reserve() per line
                                             -> OutboxMessage(StockReserved | StockReservationFailed) PENDING
                                             -> OutboxPublisher -> inventory.v1
InventoryEventsListener
  -> Order.confirm() or Order.reject()
```

## MongoDB collections per service

| Service | Collections |
|---|---|
| order-service | `orders`, `outbox`, `processed_events` |
| inventory-service | `stock_items`, `outbox`, `processed_events` |

MongoDB must run as a replica set (`rs0`) because Spring Data MongoDB uses change streams/transactions that require it.

## Kafka topics

| Topic | Producer | Consumer |
|---|---|---|
| `orders.v1` | order-service | inventory-service |
| `inventory.v1` | inventory-service | order-service |

## Integration events

All event records are defined in `events/Events.java` per service. They are plain Java records serialised as JSON. The `OrderPlaced` event consumed by inventory-service is defined in `inventory-service`'s own `Events.java` (no shared library).

## UI consoles (local only)

- Redpanda Console: http://localhost:8089
- Mongo Express: http://localhost:8091 (admin/pass); one instance, showing both services' databases

## Note on CLAUDE.md spec file

The original project spec lives in the git history. The canonical source of truth for requirements is the README.md at the repo root and the source code itself.

---

## Git conventions

### Commit messages
Use **Conventional Commits** format: `<type>(<scope>): <description>`

Common types: `feat`, `fix`, `chore`, `refactor`, `test`, `docs`, `ci`

Examples from this project:
- `feat(observability): add Prometheus metrics and Grafana monitoring stack`
- `chore(build): reorder pom.xml to Maven best-practice conventions`

### Branch naming
Use `<type>/<short-description>` kebab-case, matching the conventional commit type:
- `feature/prometheus-support`
- `fix/partial-reservation`
- `chore/pom-cleanup`

### Squashing
Squash incremental/WIP commits before merging. Each commit on `main` should represent one coherent unit of work with a single conventional commit message.

---

## Session notes (last updated 2026-02-28)

### Jackson import
Spring Boot 4 uses Jackson 3.x (`tools.jackson`), not 2.x (`com.fasterxml.jackson`). The `tools.jackson.databind.ObjectMapper` imports throughout this service are **correct** — do not change them.

### Partial-reservation fix (done)
The original `OrdersListener` iterated over line items calling `inventory.reserve()` one at a time, saving each to MongoDB immediately. If item 2 of 3 failed, item 1 was already persisted — partial state.

**Fix applied:** All MongoDB writes for a single `OrderPlaced` event now happen inside one `@Transactional` method — `InventoryApplicationService.handleOrderPlaced()`. The method covers:
1. Idempotency mark (`ProcessedEvent` save)
2. All stock reservations via private `reserveAll()` — items mutated in-memory first, committed in one `saveAll()` only if every item passes
3. `OutboxMessage` save (`StockReserved` or `StockReservationFailed`)

Domain failures (`ReservationFailedException`: unknown SKU, insufficient stock, invalid quantity) are caught **inside** the transaction so the failure path commits the idempotency mark + failure outbox message with zero stock writes. Any other exception propagates out and triggers a full rollback so the event is reprocessed.

### Reply fields (T15, #46)
Every reply carries `causationId`, the `eventId` of the `OrderPlaced` it answers. `StockReservationFailed` also
carries `reasonCode` (`INSUFFICIENT_STOCK`, `UNKNOWN_SKU`, `INVALID_QUANTITY`, from `ReservationFailureReason`) and
`sku` (the line that failed), next to the free-text `reason`, which stays for compatibility. Never remove an event
field: consumers and the acceptance specs read them. `events/EventsTest` pins the field names.

`@EnableTransactionManagement` was added to `InventoryServiceApplication`. Spring Boot auto-configures `MongoTransactionManager` because the MongoDB URI already specifies `replicaSet=rs0`.

`OrdersListener` is now a thin adapter: deserialise payload → call `inventory.handleOrderPlaced(evt)`.

### Known remaining issues (not yet fixed)
- **Failed outbox messages never retried** — `OutboxPublisher` marks them `FAILED` and never polls them again. Events can be silently dropped if Kafka is down. Planned: ATDD task T24.
- **Blocking `.get()` in `OutboxPublisher`** — synchronous Kafka send blocks the scheduler thread.
- **No index on `outbox.status`** — the 500 ms query table-scans the collection. Planned: ATDD task T24.
- **No optimistic locking on `StockItem`** — concurrent transactions on the same SKU can produce write conflicts; MongoDB will raise an error that the caller must handle/retry.
- **Most errors don't follow the error contract yet** — `ApiExceptionHandler` maps only `SkuNotFoundException` (404
  `SKU_NOT_FOUND`); other errors keep Spring's default responses. The error contract is in `docs/atdd/design.md`.

## Tests

Run with `mvn test` from this directory. Docker must be running; the platform need not be.

- **Unit** (`src/test/java/.../domain/StockItemTest`): `StockItem.reserve` rules, no Spring, well under 1 s.
- **Web layer** (`src/test/java/.../api/ApiExceptionHandlerTest`): controller and advice on standalone MockMvc, no Spring
  context.
- **Integration**: `HandleOrderPlacedTest` (transaction, outbox, idempotency), `ListInventoryTest` (paging),
  `StockLookupTest` (`GET /inventory/{sku}`), `KafkaEndToEndTest` (the Kafka pipeline). They implement `SharedContainers`, which starts one Mongo
  (`MongoDBContainer.withReplicaSet()`) and one Redpanda per test run and wires them in with `@ServiceConnection`.
  Each class carries `@DirtiesContext` so only one Spring context (with its Kafka listener and outbox poller) uses
  the shared containers at a time. Don't add `@DynamicPropertySource` or per-class containers.
- **Operational**: `ApiDocumentationTest`, `PrometheusMetricsTest`.
- Image names come from `TestImages` only.

## Images

Release images are `ghcr.io/dafywinf/inventory-service:<version>`, built by CI after semantic-release tags a
`feat`/`fix` merge (see the root README). Per-commit `sha-` images are ATDD task T04.