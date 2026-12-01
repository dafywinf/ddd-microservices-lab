# CLAUDE.md: order-service

Read the root [CLAUDE.md](../CLAUDE.md) first: it defines the implementer role, the PR flow and the test layout.

## What it does

Owns orders: create a draft, add lines, place it. Placing publishes `OrderPlaced` to `orders.v1` through the outbox.
The outcome from inventory-service (`StockReserved` or `StockReservationFailed` on `inventory.v1`) confirms or
rejects the order. Port 8081; Swagger UI at `/`.

## Layout (`com.dafywinf.order`)

| Package | Contents |
|---|---|
| `domain/` | `Order` (state machine DRAFT → PLACED → CONFIRMED/REJECTED), `OrderLine`, `OrderStatus`, `OrderRepository` |
| `app/` | `OrderApplicationService` (`@Transactional` use cases), `InventoryEventsListener`, `OutboxPublisher` |
| `api/` | `OrderController`: `POST /orders`, `POST /orders/{id}/lines`, `POST /orders/{id}/place`, `GET /orders`, `GET /orders/{id}` |
| `events/` | `Events.java`: event records, copied by hand in inventory-service (shared contracts are T20/T21) |
| `outbox/`, `idempotency/` | Outbox rows and processed-event ids in Mongo |
| `config/` | `MongoConfig` (transaction manager), `OpenApiConfig` (Swagger title version from the jar manifest) |

Mongo: database `orders`, collections `orders`, `outbox`, `processed_events`. Transactions need the replica set.
Locally the URI is `mongodb://localhost:27018/orders?replicaSet=rs0&directConnection=true`; SIT sets
`SPRING_MONGODB_URI`.

## Known gaps (each is planned work; don't fix one outside its task)

- **Domain errors return HTTP 500**: there is no `@ControllerAdvice`; `Order` throws `IllegalStateException` /
  `IllegalArgumentException`. RFC 9457 problem details are T14.
- **The rejection reason is discarded**: `Order.reject(reason)` ignores its argument and `GET /orders/{id}` has no
  reason. T15.
- **Outcome events can be lost**: `InventoryEventsListener` saves the `ProcessedEvent` before applying the outcome,
  outside one transaction, so a failure after the save drops the event. T23.
- **`FAILED` outbox rows are never retried** and there is no index on `outbox.status`. T24.
- `@KafkaListener` uses a hard-coded `groupId = "order-service"`.
