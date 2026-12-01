# ddd-lab: ATDD Restructure Design Proposal

Dec 1, 2026 · @Dafydd

Move the behavioural tests for order-service and inventory-service into a separate spec repo. Those specs run as executable specifications against built images: under Testcontainers per service, then against SIT after each Argo CD rollout. Fix the test foundations first, and let the first red specs drive the behaviour gaps the report found.

> **Revised Dec 1, 2026** after T01 and T02, and a review against the code and the deploy repo. Corrections are
> folded in below: the shared test fixture and Mongo replica set, the reason for the Mongo-key fix, `sha-` image
> ownership, where the PostSync Job lives, schema validation without a wire-format change, and how `@Pending`
> specs behave in service CI.

## What the report tells us

ddd-lab is a near-ideal first ATDD target. It has two services and one end-to-end flow, and everything a client or neighbour sees goes through REST or two topics (`orders.v1`, `inventory.v1`). So specs never need to touch Mongo.

The weak points are the test foundations and a set of behaviours nobody has specified:

| Finding | Why it matters for ATDD | Treat as |
| --- | --- | --- |
| Copy-pasted Mongo start-up with `Thread.sleep(1_500)` before PRIMARY | Likely cause of order-service's 11/22 errors (Mongo connection refused). A suite nobody trusts can't be a contract. | Foundation fix (done, T01; the errors weren't reproduced locally) |
| Images only built after a release | The component tier has to test an image of the commit under test | Foundation fix |
| order-service uses Boot 3 key `spring.data.mongodb.uri` | Boot 4 ignores it, so local `mvn spring-boot:run` used `localhost:27017/test`. SIT and the component tier were never affected: they set `SPRING_MONGODB_URI`, which Boot 4 reads. | Foundation fix (done, T02) |
| No pure unit tests; domain logic only exercised via Spring contexts | Implementer agents lose their fast feedback loop | Foundation fix |
| Domain errors return HTTP 500 | Specs for "can't place an empty order" need a real error contract | Red spec |
| Rejection reason not stored | Client can't see why an order was rejected | Red spec |
| order-service marks an outcome event processed before applying it, outside a transaction | Outcomes can be lost silently on redelivery | Red spec |
| Outbox `FAILED` messages never retried; no DLQ | Events lost after a broker blip | Red spec (later phase) |
| Event records copied into both services, nothing enforcing they match | Schema drift goes undetected | Spec-repo Kafka drivers act as the contract |

"Red spec" means you write the desired behaviour as a spec first. It fails, and the implementer agent fixes the service. That is ATDD earning its keep on day one.

## Target structure

This adds one repo to the two you already have. The new repo is a test runner, not a library. It runs against images, so the services never compile against it. The one deliberate exception is the `contracts/` artefact (see [Event contract](#event-contract-json-schema-in-redpandas-schema-registry)): services depend on it so event schemas have a single owner.

| Repo | Owns | Who writes |
| --- | --- | --- |
| `ddd-microservices-lab` (existing) | Service code, unit and integration tests, image build | Implementer agent |
| `ddd-microservices-lab-acceptance` (new) | Specs, DSL, drivers, Testcontainers and SIT wiring, a runner image | DSL builder agent; you approve |
| `ddd-microservices-lab-deploy` (existing) | Helm chart, SIT values, Argo CD apps, plus a PostSync spec Job | As today |

```text
ddd-microservices-lab-acceptance/
  pom.xml                      # Java 25, JUnit 5, Testcontainers 2.x, Allure
  src/test/java/.../specs/
    inventory/ReserveStockSpec.java
    orders/OrderLifecycleSpec.java
    flows/PlaceOrderFlowSpec.java      # @Subsystem only
  src/main/java/.../dsl/       # Inventory, Orders, Stock DSL classes
  src/main/java/.../drivers/
    http/                      # REST drivers per service
    kafka/                     # publish/observe on orders.v1, inventory.v1
    fakes/                     # fake inventory responder, fake order publisher
  src/main/java/.../env/
    ComponentEnvironment.java  # Testcontainers: image + Mongo + Redpanda
    SitEnvironment.java        # service DNS in the SIT namespace
  Dockerfile                   # runner image for the subsystem tier
```

**Version coupling.** The service repo pins the spec version in an `acceptance.version` file. Renovate already bumps image tags in your deploy repo, so it bumps this file too. A spec change only reaches a service when that bump is merged, and the bump PR shows exactly which specs changed.

**Tiers.** `@Component("inventory-service")` and `@Component("order-service")` specs run per service under Testcontainers. `@Subsystem` specs run in SIT. Many specs carry both tags, and only the drivers differ.

## The DSL and first spec backlog

The vocabulary already exists in your tests and glossary: seed, place, line, reserve, confirm, reject. The DSL just makes it the only way a spec can talk to the system.

```java
@Component("inventory-service") @Subsystem
class ReserveStockSpec extends AcceptanceSpec {

  @Test void reservesEveryLineWhenStockIsSufficient() {
    stock.seed("sku: SKU-A", "available: 10");
    stock.seed("sku: SKU-B", "available: 5");
    orders.place("order: o1", "line: SKU-A x2", "line: SKU-B x1");
    stock.confirmReserved("order: o1");
    stock.confirmLevel("sku: SKU-A", "available: 8", "reserved: 2");
  }

  @Test void reservesNothingWhenAnyLineIsShort() {
    stock.seed("sku: SKU-A", "available: 10");
    stock.seed("sku: SKU-B", "available: 1");
    orders.place("order: o2", "line: SKU-A x3", "line: SKU-B x5");
    stock.confirmReservationFailed("order: o2", "reason: insufficient stock");
    stock.confirmLevel("sku: SKU-A", "available: 10", "reserved: 0");
  }
}
```

**One sentence, two drivers.** `orders.place(...)` means different things per tier. At inventory's component tier, the driver publishes `OrderPlaced` straight to `orders.v1`, because order-service isn't running. At the subsystem tier it calls `POST /orders`, `/lines` and `/place` on order-service. The spec doesn't change. For order-service's component tier, a fake inventory driver answers `OrderPlaced`. The spec scripts it, for example `stock.willReject("sku: SKU-B")`.

**Aliasing.** The DSL adds a per-test suffix to every SKU and order ID, so `SKU-A` becomes `SKU-A-7f3c`. This matters because `/inventory/seed` overwrites. With aliasing, specs share one set of containers or one SIT, and can run in parallel.

**Allure stays.** Annotate DSL methods with `@Step`, and the existing Allure reporting turns each spec run into a readable story.

**First backlog**, in priority order:

| Spec | Tier | Expected today |
| --- | --- | --- |
| Sufficient stock reserves every line | Inventory C, S | Green |
| Any short line reserves nothing | Inventory C, S | Green |
| Unknown SKU fails reservation | Inventory C | Green |
| Duplicate `OrderPlaced` reserves once | Inventory C | Green |
| Placed order is confirmed when stock is reserved | Order C, S | Green |
| Rejected order shows the reason | Order C, S | **Red**: reason not stored |
| Placing an empty order is refused with a 4xx | Order C | **Red**: returns 500 |
| Lines can't be added to a placed order | Order C | **Red**: returns 500 |
| Duplicate outcome event changes status once | Order C | Green (check) |
| An outcome that can't be applied lands on a dead-letter topic | Order C | **Red**: marked processed and dropped |

C = component tier, S = subsystem tier. Green rows prove the harness works. Red rows are the first real ATDD work for the implementer agent.

## Component tier: Testcontainers in the spec repo

One environment class starts each service's real image with real infrastructure on a shared network. It starts once per test run, not once per class.

- **Mongo:** Testcontainers `MongoDBContainer` built with `.withReplicaSet()`, which starts a single-node replica set and waits until it's primary. In Testcontainers 2.x the replica set is opt-in: without that call Mongo runs standalone and every transaction fails with `Transaction numbers are only allowed on a replica set member or mongos` (found in T01). This removes the hand-rolled `rs.initiate` and the 1.5 s sleep.
- **Redpanda:** `RedpandaContainer`. Topics are created up front with the Kafka AdminClient, mirroring SIT's `redpanda-create-topics` PostSync job (infra app), so specs never depend on auto-creation.
- **Service under test:** `GenericContainer("ghcr.io/dafywinf/inventory-service:" + sut.version)`, with `SPRING_MONGODB_URI` and `SPRING_KAFKA_BOOTSTRAP_SERVERS` pointing at the containers. It waits on `/actuator/health`.
- **Singleton containers:** started in a JUnit extension and shared by every spec, which aliasing makes safe. Expect well under a minute per service for the whole tier. Before T01 a single service test class cost 7–26 s; after it, each service's whole integration suite takes 45–50 s.
- **Async:** the Kafka driver keeps one consumer per topic for the whole run, with partition assignment awaited once. `confirm…` methods use bounded Awaitility polls (5 s default). This avoids the rebalance-delay flake noted in your current end-to-end tests.

**Images for unreleased commits.** The service CI `build` job runs `docker build` after `mvn verify`, tagging `sha-<shortsha>`, and runs the component specs against that local image in the same job. On `main` it also pushes the `sha-` tag.

The `build` job owns the `sha-` tag. Today the release job also pushes `sha-<short>`, and because semantic-release tags the merge commit itself, a `feat`/`fix` merge would push that tag twice from two different builds. So the release job stops rebuilding: it promotes the tested `sha-` image to `:<version>`. That means SIT runs the image the component specs passed. How the release version reaches a promoted image (today the jar gets it from `-Drevision` at build time) is an open choice; T04 proposes an option.

## Subsystem tier: specs against SIT

SIT already deploys both services, Mongo and Redpanda together on k3s. What's missing is anything that checks SIT after a rollout. Use it, rather than building ephemeral namespaces first.

- **Runner image.** The spec repo publishes `ghcr.io/dafywinf/ddd-lab-acceptance:<version>`, a JRE image that runs the `@Subsystem` specs with `-Dsut.env=sit`.
- **Argo CD PostSync hook.** Each SIT Argo CD app renders `charts/spring-service` with a values file from `environments/sit/`, so a Job dropped into `environments/sit/` would never be deployed, and the infra app (which owns `redpanda-create-topics`) doesn't sync on an image bump. Instead the Job is a template in `charts/spring-service`, annotated `argocd.argoproj.io/hook: PostSync`, rendered only when a values flag (for example `acceptance.enabled`) is on. Both services' SIT values turn it on, so a Renovate bump of either service runs the subsystem specs after its sync. Drivers use service DNS (`http://order-service:8081`, `redpanda-0.redpanda:9092`), so no ingress is needed.
- **Results.** The Job writes Allure results to a PVC or pushes them to the spec repo's GitHub Pages. A failed Job marks the Argo CD sync as failed, which is visible in the UI and alertable through your existing Prometheus/Grafana.
- **Isolation.** Aliasing keeps spec data separate from anything else in SIT. Specs never seed shared SKUs without an alias.

The obvious first `@Subsystem`-only spec is the flow nothing tests today:

```java
@Subsystem
class PlaceOrderFlowSpec extends AcceptanceSpec {
  @Test void orderIsConfirmedAndStockReservedWhenStockIsAvailable() {
    stock.seed("sku: ABC-123", "available: 10");
    orders.place("order: o1", "line: ABC-123 x2");
    orders.confirmStatus("order: o1", "status: CONFIRMED");
    stock.confirmLevel("sku: ABC-123", "available: 8", "reserved: 2");
  }
}
```

**Limitation to accept for now.** Argo CD is pull-based, so a PostSync failure tells you SIT is broken *after* the rollout. That's fine for SIT. If you add a later environment, gate Renovate's promotion into it on the SIT spec result. Ephemeral per-PR namespaces (a `helm install` of the shared chart into `acc-<sha>`) can come later, if SIT contention becomes a problem.

## What happens to the existing 44 tests

Behavioural scenarios move to the spec repo. Tests of mechanisms (outbox, idempotency internals, docs, metrics) stay in the service repo as integration tests, on one shared fixture. Domain rules get fast unit tests.

| Today | Becomes | Where |
| --- | --- | --- |
| `KafkaEndToEndTest` (both services) | Component specs: reserve, fail, confirm, reject | Spec repo |
| `ListOrdersTest`, `ListInventoryTest` | Component specs for paging and ordering, seeded only via REST | Spec repo |
| `HandleOrderPlacedTest`, `PlaceOrderTest` | Scenarios move to specs. Keep 1–2 integration tests that assert the outbox row and `processed_events` are written in one transaction. | Both |
| `ApiDocumentationTest`, `PrometheusMetricsTest` | Keep as operational checks; not domain behaviour | Service repo |
| (none) | Unit tests for the `Order` state machine and `StockItem.reserve` | Service repo |
| 10 copies of container start-up | Done in T01: one `SharedContainers` interface per service with static `@ServiceConnection` fields for `MongoDBContainer` (`.withReplicaSet()`) and `RedpandaContainer`. Each integration test implements it and carries `@DirtiesContext`. | Service repo |

Why an interface and not a `@TestConfiguration`: in Boot 4.2, containers declared as `@Bean`s are closed when their context closes, so they can't be singletons across contexts that get closed. Keeping contexts open isn't safe either: each cached context keeps its `@KafkaListener` (hard-coded group IDs) and 500 ms outbox poller running against the shared containers. Static fields on an interface the tests implement are a supported Boot pattern that Spring never stops, and `@DirtiesContext` keeps one context alive at a time.

Don't delete anything until its replacement spec is green at the component tier. The migration happens in the rollout plan's phase 5, not up front.

## Agent roles and guardrails

| Role | Session in | Can change | Key instruction |
| --- | --- | --- | --- |
| DSL builder | Spec repo | `dsl/`, `drivers/`, `env/`; drafts `specs/` for your edit | "Specs must reach the service only through REST and the two topics. Never Mongo." |
| Reviewer | Spec repo CI (`claude -p`) plus a `spec-reviewer` subagent | PR comments only | Vacuous assertions, weakening defaults, drivers hiding failures, internals leaking into specs |
| Implementer | Service repo | `order-service/`, `inventory-service/` | "Make the listed failing specs pass. You cannot change specs. If a spec looks wrong, stop and say why." |
| You | Spec repo PRs | Approve | Read every spec line |

**Concrete set-up in these repos:**

- **Spec repo:** a `CLAUDE.md` for the builder role. A `.claude/agents/spec-reviewer.md`. CODEOWNERS requiring your approval. A GitHub Actions job running the reviewer headless on each PR.
- **Service repo:** a root `CLAUDE.md` for the implementer role, plus an order-service `CLAUDE.md`. Fix the stale inventory one, which still says "No tests". The spec repo is available only as a read-only checkout at the pinned version. The session has no push rights there.
- **PR-only flow.** Every task ends with a PR, which needs a branch push, so agents keep `git push`. The control is a GitHub ruleset on `main` in each repo: changes only via PR, with required checks, and no direct pushes. That binds people, agents and CI alike. `main` currently has no protection. A project `.claude/settings.json` adds a deny for pushing to `main` as a reminder, not as the control. The existing `git push` allow lives in `.claude/settings.local.json`, which is personal and git-ignored, so it isn't changed by a commit.

**Pending specs and the red-check.** A spec for unbuilt behaviour is merged tagged `@Pending`. Spec-repo CI runs everything against the latest released images, and checks two things. Every `@Pending` spec must fail, which proves the spec can detect the gap. Every other spec must pass. Neither role ever edits the other's repo.

In **service CI**, the component specs that aren't `@Pending` are the gate. `@Pending` specs also run, but only as information: the job reports which of them now pass and never fails on them. Otherwise the implementer's fix would fail its own build. When a service release makes a pending spec pass, the spec repo's red-check goes red on `main`. That is the expected signal for the builder session to remove the tag in a follow-up PR (T16).

## Where specs run

The same spec set runs at two points. Component specs gate every service commit. Subsystem specs check SIT after every rollout. Spec changes reach the services only through a reviewed, tagged release and a Renovate bump.

&#91;embedded content: where specs run · three repos, two spec stages\]

The highlighted boxes are the two spec stages. Everything else is your existing pipeline, plus the spec repo's own review loop.

## Rollout plan

1. **Foundations** (service repo, implementer session). Shared `@ServiceConnection` test fixture, Boot 4 Mongo key in order-service, `sha-` images built in CI, and unit tests for `Order` and `StockItem`. *Exit:* all 44 service tests green locally and in CI three runs in a row (met locally in T01).
2. **Spec repo and inventory specs** (builder and reviewer sessions). Skeleton, component environment, HTTP and Kafka drivers, and the four inventory specs. Wire the service CI to run them against the commit's image. *Exit:* four green specs; a deliberately broken image turns them red.
3. **Order specs, including the red ones.** Fake inventory driver; confirmed, rejected-with-reason and 4xx specs merged as `@Pending`. The implementer fixes the service until they pass. *Exit:* no `@Pending` order specs left; rejection reason visible via `GET /orders/{id}`.
4. **Subsystem tier in SIT.** Runner image, PostSync Job in the deploy repo, `PlaceOrderFlowSpec`. *Exit:* a Renovate bump to SIT triggers a green spec run visible in Argo CD and Allure.
5. **Prune and harden.** Retire the service tests superseded by specs. Land the contracts module and schema registry, then the DLT and outbox-retry specs as `@Pending`. Renovate bumps `acceptance.version`. *Exit:* service repo holds only unit, mechanism and operational tests.

## Decisions

### Error contract: RFC 9457 problem details with error codes

Every 4xx and 5xx response is `application/problem+json` with a stable `code` extension. Specs assert `code` and status, never `detail` text.

| Case | Status | `code` |
| --- | --- | --- |
| Malformed body, quantity ≤ 0, page size outside 1–100 | 400 | `VALIDATION_FAILED` |
| Unknown order | 404 | `ORDER_NOT_FOUND` |
| Add lines to, or place, an order that isn't DRAFT | 409 | `ORDER_NOT_DRAFT` |
| Place an empty order | 422 | `ORDER_EMPTY` |

Implementation: specific domain exceptions replace `IllegalStateException` and `NoSuchElementException`. One `@RestControllerAdvice` extends `ResponseEntityExceptionHandler` and maps each to a `ProblemDetail` with `code` set. `spring.mvc.problemdetails.enabled=true` covers framework errors. Rejection reasons use the same code style: `INSUFFICIENT_STOCK` and `UNKNOWN_SKU`, with `sku` as a separate field. They are stored on the order and returned by `GET /orders/{id}`.

### Event contract: JSON Schema in Redpanda's Schema Registry

- Each event (`OrderPlaced`, `StockReserved`, `StockReservationFailed`) gets a JSON Schema. Plain JSON stays on the wire, so there's no Avro migration and no change for consumers.
- Schemas live in a `contracts/` module of the spec repo and go through the same review and approval as specs. The module is published as its own small artefact. Services generate or validate their event records from it, which replaces the two copied `Events.java` files.
- **The registry stores schemas and checks compatibility only.** Use Redpanda's built-in registry, with compatibility mode `BACKWARD` on each subject. CI fails a contracts PR that breaks compatibility. The SIT `redpanda-create-topics` PostSync job registers schemas alongside the topics.
- **Validation happens inside the services, not in the serialiser.** Registry-aware serialisers prefix every message with a magic byte and a 4-byte schema ID. Both services read with `StringDeserializer` plus Jackson, and so would the spec drivers, so that prefix would break every consumer at once. Instead a producer validates the payload against the schema from the contracts artefact before writing its outbox row, and a consumer validates before handling. Both use a JSON Schema validator library, and the message stays plain JSON.
- The spec repo's Kafka drivers validate every message they observe against the schema, so a producer drifting from the contract fails a spec.

### Outbox: retry with back-off, then park

- Outbox rows gain `attempts` and `nextAttemptAt`. A failed send increments `attempts` and schedules a retry with exponential back-off (for example 1 s, doubling, capped at 5 min).
- After a maximum number of attempts (for example 10), the row becomes `PARKED`. A Prometheus counter and Grafana alert fire on any parked row.
- **Per-order ordering:** a later message for the same `aggregateId` isn't sent while an earlier one is awaiting retry.
- Add an index on `status` plus `nextAttemptAt`. Each service runs one replica today. If that changes, the publisher needs a lease so two pods don't send the same row.

### Consumers: retry, then dead-letter topic

- Configure Spring Kafka's `DefaultErrorHandler` with exponential back-off (for example 3 attempts) and a `DeadLetterPublishingRecoverer`. Failed records go to a per-topic DLT (`orders.v1.dlt`, `inventory.v1.dlt`) with the exception in headers.
- Non-retryable errors skip straight to the DLT: deserialisation failures, schema violations, and an outcome for an unknown or non-PLACED order.
- Fix order-service idempotency: the `processed_events` insert and the state change happen in one transaction. A failure therefore leaves the event unprocessed, so it is retried and then dead-lettered rather than silently lost.
- Alert on any DLT message. A small replay tool (`rpk` plus a script) re-publishes from the DLT after a fix.

### Specs these decisions add

| Spec | Tier | Expected today |
| --- | --- | --- |
| Empty order refused with 422 `ORDER_EMPTY` | Order C | **Red** |
| Line added to placed order refused with 409 `ORDER_NOT_DRAFT` | Order C | **Red** |
| Unknown order returns 404 `ORDER_NOT_FOUND` | Order C | **Red** |
| Rejected order shows `INSUFFICIENT_STOCK` and the SKU | Order C, S | **Red** |
| Malformed `OrderPlaced` lands on `orders.v1.dlt` | Inventory C | **Red** |
| Outcome for an unknown order lands on `inventory.v1.dlt` | Order C | **Red** |
| Placed order is still published after a broker outage | Order C | **Red** (pause the Redpanda container mid-spec) |
| Every event observed matches its registered schema | All | **Red** until schemas exist |

These replace the "4xx" and "dead-letter" rows in the first backlog, and phase 5 becomes these specs plus the implementation behind them.
