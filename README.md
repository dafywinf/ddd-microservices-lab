# DDD Microservices Lab

**Spring Boot 4 + MongoDB + Redpanda (Kafka) + Event‑Driven + Outbox**

A minimal learning project for Domain Driven Design (DDD) in
microservices using Spring Boot 4.\
Two services communicate via events from the start and each owns its own
database.

------------------------------------------------------------------------

## Services

-   **order-service** manages Orders and publishes `OrderPlaced`
-   **inventory-service** manages stock and reacts to orders
-   **Redpanda** provides Kafka-compatible event streaming
-   **A MongoDB database per service** provides isolated persistence
-   **Outbox pattern** ensures reliable event publishing

------------------------------------------------------------------------

## Architecture Overview

### Bounded Contexts

-   Order
-   Inventory

Each context:

-   Owns its own MongoDB
-   Publishes integration events
-   Consumes only public events from other services
-   Does not share domain models

### Event Flow

1.  Client creates order
2.  Order is placed → `OrderPlaced` event written to outbox
3.  Outbox publisher sends event to `orders.v1`
4.  Inventory consumes event and reserves stock
5.  Inventory publishes outcome:
   -   `StockReserved`
   -   `StockReservationFailed`
6.  Order consumes outcome and updates status:
   -   `CONFIRMED`
   -   `REJECTED`

------------------------------------------------------------------------

## Technology Stack

-   Java 25
-   Spring Boot 4
-   Spring Data MongoDB
-   Spring Kafka
-   MongoDB per service
-   Redpanda (Kafka compatible broker)
-   Docker Compose
-   Allure Test Reporting

------------------------------------------------------------------------

## Prerequisites

Install:

-   Docker
-   Docker Compose
-   Java 25
-   Maven 3.9+

Verify:

``` bash
docker --version
mvn -version
java -version
```

------------------------------------------------------------------------

## First Time Startup

### 1. Start infrastructure

``` bash
docker compose -f platform/platform.yml up -d
```

### 2. MongoDB

Nothing to do. The platform runs one MongoDB as a single-node replica set (required for `@Transactional`), and
`mongo-inventory-init` initialises it on start-up. It is published on host port 27018. Each service keeps its own
database on it: `orders` for order-service, `inventory_db` for inventory-service. SIT is laid out the same way.

### 3. Start services

Terminal 1:

``` bash
cd order-service
mvn spring-boot:run
```

Terminal 2:

``` bash
cd inventory-service
mvn spring-boot:run
```

### 4. Seed inventory

``` bash
curl -X POST http://localhost:8082/inventory/seed   -H "Content-Type: application/json"   -d '{"sku":"ABC-123","available":10}'
```

### 5. Create and place an order

``` bash
ORDER_ID=$(curl -s -X POST http://localhost:8081/orders | python3 -c 'import sys,json; print(json.load(sys.stdin)["id"])')

curl -X POST http://localhost:8081/orders/$ORDER_ID/lines   -H "Content-Type: application/json"   -d '{"sku":"ABC-123","quantity":2}'

curl -X POST http://localhost:8081/orders/$ORDER_ID/place
```

### 6. List orders

Newest first, one page at a time (`page` from 0, `size` 1-100, default 20):

``` bash
curl "http://localhost:8081/orders?page=0&size=10"
```

Stock works the same way, sorted by SKU, with the available and reserved quantities:

``` bash
curl "http://localhost:8082/inventory?page=0&size=10"
```

------------------------------------------------------------------------

## API documentation

Each service serves Swagger UI and its OpenAPI document (springdoc-openapi):

| Service | Swagger UI | OpenAPI JSON |
|---|---|---|
| order-service | http://localhost:8081/swagger-ui.html | http://localhost:8081/v3/api-docs |
| inventory-service | http://localhost:8082/swagger-ui.html | http://localhost:8082/v3/api-docs |

In SIT: https://order-service-sit.192-168-86-10.sslip.io/swagger-ui.html and
https://inventory-service-sit.192-168-86-10.sslip.io/swagger-ui.html. The version in the page title is the release.

------------------------------------------------------------------------

## Release and delivery

Every merge to `main` whose PR title starts `feat:` or `fix:` releases the services it changed: a version per
service (`order-service-v1.4.1`), a GitHub Release, and an image `ghcr.io/dafywinf/<service>:<version>`. Renovate
then moves the SIT environment on the homelab cluster to it, through
[ddd-microservices-lab-deploy](https://github.com/dafywinf-homelab-platform/ddd-microservices-lab-deploy).

How it all works, with diagrams: [docs/release-and-delivery.md](docs/release-and-delivery.md).

------------------------------------------------------------------------

## Testing & Reporting

The project includes BDD-style testing with Allure reporting.

Run tests:

``` bash
mvn clean test
```

Generate and serve Allure report:

``` bash
mvn allure:serve
```

### Reports from CI

| Where | What |
|---|---|
| [order-service](https://dafywinf.github.io/ddd-microservices-lab/order-service/) · [inventory-service](https://dafywinf.github.io/ddd-microservices-lab/inventory-service/) | The latest `main` build's Allure report, with trends across earlier `main` builds |
| A pull request's comments | One comment per service with the pass/fail counts and that build's report, updated on every push |
| The top of any Actions run | The same summary, failing tests and a download link for the report (one `index.html`, kept for 30 days) |

### What the tests cover

Each service has three kinds of test. They need Docker but no running platform: Testcontainers starts one Mongo
(as a replica set) and one Redpanda per test run, shared by every integration test through `SharedContainers`.

| Kind | Tests | What they prove |
|---|---|---|
| Unit (no Spring, under 1 s) | `domain/OrderTest`, `domain/StockItemTest` | The `Order` state machine and `StockItem.reserve` rules |
| Integration | `PlaceOrderTest`, `HandleOrderPlacedTest`, `ListOrdersTest`, `ListInventoryTest`, `KafkaEndToEndTest` | Transactions, outbox and idempotency against real Mongo and Redpanda; paging; the Kafka pipeline end to end |
| Operational | `ApiDocumentationTest`, `PrometheusMetricsTest` | The OpenAPI document and `/actuator/prometheus` |

Behavioural scenarios are moving to a separate acceptance-spec repo that runs against built images. See
[docs/atdd/design.md](docs/atdd/design.md) and the task list in [docs/atdd/tasks.md](docs/atdd/tasks.md).

------------------------------------------------------------------------

## Redpanda Console

http://localhost:8089

Use it to inspect topics and events.

------------------------------------------------------------------------

## Topics

-   `orders.v1`
-   `inventory.v1`

Kafka key: `orderId`

------------------------------------------------------------------------

## Domain Model Summary

### Order States

-   DRAFT
-   PLACED
-   CONFIRMED
-   REJECTED

### Rules

-   Cannot place empty order
-   Cannot confirm before placement
-   Cannot reject after confirmation

### Inventory Rules

-   Cannot reserve more stock than available

------------------------------------------------------------------------

## Outbox Pattern

Each service:

1.  Updates aggregate
2.  Writes integration event to outbox collection
3.  Background publisher sends events to Kafka
4.  Marks message as SENT

Prevents lost events and dual-write problems.

------------------------------------------------------------------------

## Idempotency

Each consumer stores processed `eventId`.

Prevents:

-   duplicate reservations
-   duplicate confirmations
-   replay side effects

------------------------------------------------------------------------

## Reset Environment

``` bash
docker compose -f platform/platform.yml down -v
docker compose -f platform/platform.yml up -d
```

Reinitialise replica sets.

```
docker exec -it mongo-orders mongosh --eval 'rs.initiate({_id:"rs0",members:[{_id:0,host:"mongo-orders:27017"}]})'
docker exec -it mongo-inventory mongosh --eval 'rs.initiate({_id:"rs0",members:[{_id:0,host:"mongo-inventory:27017"}]})'
```

--------------------------------------------------

## Troubleshooting

### Services cannot connect to Mongo

-   Replica set not initialised

### Events missing

-   Check Redpanda is running
-   Check outbox publisher logs
-   Check topic names

### Order stuck in PLACED

-   Inventory may have failed
-   Check inventory logs and events

------------------------------------------------------------------------

## Purpose

This project teaches:

-   Domain Driven Design in practice
-   Bounded contexts
-   Aggregates and invariants
-   Integration events
-   Event-driven microservices
-   Outbox reliability pattern
-   Idempotent consumers
-   Eventual consistency

**Intentionally minimal and not production hardened.**
