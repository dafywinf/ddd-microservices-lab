# ddd-lab ATDD restructure: work tasks

Source design: `docs/atdd/design.md` (exported from the design proposal doc, revised Dec 1, 2026).

Each task is one Claude Code session and one PR. Run tasks in ID order unless the
dependencies say otherwise. Tasks marked **(you)** need your own judgement or set-up
and can't be fully delegated.

## How to run a task

Start a fresh Claude Code session in the repo named in the task. Use this prompt:

```text
Read docs/atdd/design.md and docs/atdd/tasks.md. Do task TNN only.
Stay inside its scope. Work on a branch named atdd/tNN-<short-name>.
When the "Done when" checks pass, open a PR whose description lists each check
and how you verified it. If anything in the task conflicts with the code you
find, stop and explain rather than improvising.
```

Sessions by role:
- **Implementer:** `ddd-microservices-lab` (service repo). Never edits the spec repo.
- **Builder:** `ddd-microservices-lab-acceptance` (spec repo). Never edits service code.
- **Reviewer:** a fresh session, or the CI job from T10, pointed at a spec-repo PR.
- **Deploy:** `ddd-microservices-lab-deploy`.

---

## Phase 1: Foundations (service repo, implementer)

### T01: Shared test fixture for Mongo and Redpanda (done, #36)
- **Session:** implementer · **Depends on:** none
- **Do:** Share one singleton `MongoDBContainer` and `RedpandaContainer` per service through
  `@ServiceConnection`. Replace the ten copied `static {}` start-up blocks and every
  `rs.initiate` / `Thread.sleep(1_500)`. Keep `TestImages` as the single source of image names.
- **As built:** a `SharedContainers` interface per service with static `@ServiceConnection`
  fields, implemented by each integration test, plus `@DirtiesContext` on each class. It's an
  interface rather than a `@TestConfiguration` because Boot closes container beans with their
  context; the design explains why. `MongoDBContainer` needs `.withReplicaSet()` in
  Testcontainers 2.x. The four `@EmbeddedKafka` tests now use the shared Redpanda.
- **Out of scope:** changing what any test asserts.
- **Done when:** all 44 tests pass locally three runs in a row. No `Thread.sleep` remains
  in container set-up. Suite time is recorded in the PR, before and after.
  *Result:* 3/3 green; order-service 101 s → 48–50 s, inventory-service 71 s → 45–47 s.

### T02: Fix order-service Mongo config key (done, #37; deploy follow-up: deploy repo #16)
- **Session:** implementer · **Depends on:** none
- **Do:** In order-service `application.yml`, replace `spring.data.mongodb.uri` with the
  Boot 4 key `spring.mongodb.uri`. *Amended:* the platform has no Mongo on 27017, so the
  value is now `mongodb://localhost:27018/orders?replicaSet=rs0&directConnection=true`. That's
  the shared platform Mongo with its own `orders` database, laid out like SIT. The README
  step for the non-existent `mongo-orders` was corrected.
- **Done when:** `mvn spring-boot:run` connects to the platform Mongo, and tests pass.
  Follow-up for the deploy session: remove the duplicate `SPRING_DATA_MONGODB_URI` env and
  its comment from `environments/sit/order-service.yaml`.

### T03: Unit tests for domain rules (done, #39)
- **Session:** implementer · **Depends on:** none
- **Do:** Add pure JUnit tests (no Spring) for:
  - the `Order` state machine: draft → placed → confirmed/rejected, lines only on DRAFT,
    quantity > 0, empty order can't be placed, place only from DRAFT, confirm and reject
    only from PLACED;
  - `StockItem.reserve`: qty ≤ 0, insufficient stock, and the available/reserved arithmetic.
- **Notes:** assert today's exception types (`IllegalStateException`,
  `IllegalArgumentException`); T14 replaces them with domain exceptions and updates these
  tests. Don't assert anything about the rejection reason: `reject(reason)` discards it
  today, and storing it is T15's red spec.
- **Done when:** the new tests run in under 1 s per service and cover every rule listed.

### T04: Build an image for every commit (done, #41)
- **Decision (Dec 2, 2026):** the proposed option: stamp `APP_VERSION` at promotion. Implemented in this task.
- **Session:** implementer · **Depends on:** none
- **Do:**
  - In both service CI workflows, run `docker build` after `mvn verify` in the `build` job,
    and tag the image `sha-<shortsha>`. On `main`, push the `sha-` tag to GHCR.
  - The `build` job becomes the only job that pushes a `sha-` tag. Today the release
    `image` job also pushes `sha-<short>`. semantic-release has no release commit here
    (no `@semantic-release/git`), so the release tag sits on the merge commit itself, and a
    `feat`/`fix` merge would push the same tag twice from two different builds.
  - Change the release `image` job to promote the tested `sha-` image to `:<version>`
    instead of rebuilding it. Releases, tags and Renovate triggering otherwise stay as they are.
- **Open decision (propose, don't implement): where the version lives.** Today the jar
  gets it at build time from `-Drevision`, in three places: the manifest's
  `Implementation-Version` (read by `OpenApiConfig` for the Swagger title, which the README
  says shows the release), `META-INF/build-info.properties` (`/actuator/info`'s
  `build.version`), and the `org.opencontainers.image.version` label. A `main` build
  happens before semantic-release decides whether there is a release and what its number is,
  so a promoted image can't carry the release version in its jar.
  - **Proposed: stamp the version as configuration at promotion.**
    - **Build job:** builds the jar with `-Drevision=0.0.0-sha.<short>`, so an unreleased
      image names its commit rather than `0.0.0-SNAPSHOT`.
    - **Release `image` job:** builds a two-line Dockerfile `FROM <image>:sha-<short>` with
      `ENV APP_VERSION=<version>` and the OCI version label, and pushes it as `:<version>`.
      `ENV` and `LABEL` add no filesystem layer, so the jar and every layer are
      byte-identical to the image the specs tested.
    - **The app** reads `APP_VERSION` and falls back to the jar's version: `OpenApiConfig`
      for the Swagger title, and `/actuator/info` (for example
      `info.app.version: ${APP_VERSION:...}` next to build-info, or a small `InfoContributor`).
    - **Trade-off:** `:<version>` has a different digest from `sha-<short>`; the
      `org.opencontainers.image.revision` label ties the two together.
  - **Alternative:** a pure re-tag (`docker buildx imagetools create -t :<version>
    :sha-<short>`), with the same digest. The release version then lives only in the image
    tag, and the Swagger title and `/actuator/info` show `0.0.0-sha.<short>` plus the Git
    commit. Simpler, but it drops what the README promises about the Swagger title.
  - Record the choice in the PR. If the proposed option is chosen, the `APP_VERSION`
    fallback in the app is part of this task.
- **Done when:** a PR build produces a local image, and a merge to main pushes
  `ghcr.io/dafywinf/<service>:sha-<shortsha>` exactly once. A release promotes that image
  to `:<version>` without running `mvn package` again.

### T05: Agent housekeeping in the service repo (you + implementer) (done, #40)
- **Session:** implementer · **Depends on:** T01
- **Do:**
  - Add a root `CLAUDE.md` describing the implementer role: it can't edit specs, makes
    failing specs pass, and stops and explains if a spec looks wrong.
  - Add `order-service/CLAUDE.md`.
  - Fix the stale `inventory-service/CLAUDE.md` (line 168 still says "No tests"; lines
    47–48 still initialise the non-existent `mongo-orders`) and any remaining README
    gaps on tests and images. The `platform.yml` gap itself was closed in T02 by correcting
    the docs.
  - Add a project `.claude/settings.json` that denies pushing to `main`. Agents keep branch
    pushes, because every task ends with a PR.
  - **(you)** Add a GitHub ruleset on `main` in each repo: changes only via PR, with
    required status checks, and no direct pushes. This is the actual control; the
    settings file is a reminder.
  - **(you)** Remove `Bash(git push:*)` from your own `.claude/settings.local.json` if you
    want the prompt back. That file is personal and git-ignored, so no commit can change it.
- **Done when:** the docs match reality, a direct push to `main` is rejected by GitHub, and
  a branch push plus PR still works.

---

## Phase 2: Spec repo and inventory specs

### T06: Create the spec repo skeleton (you + builder) (done, spec repo #1)
- **Session:** builder · **Depends on:** none (you create the empty repo first)
- **Do:**
  - Create the Maven project (Java 25, JUnit 5, Testcontainers 2.x, Allure, Awaitility).
  - Add the `@Component(service)`, `@Subsystem` and `@Pending` tag annotations and an
    `AcceptanceSpec` base class.
  - Add aliasing: a per-test suffix on SKUs and order IDs.
  - Add `CLAUDE.md` for the builder role, CODEOWNERS requiring you on `specs/` and
    `contracts/`, and `.claude/agents/spec-reviewer.md` holding the review checklist from
    the design.
- **Done when:** `mvn verify` runs a placeholder spec, and CI runs on PRs.

### T07: Component environment for inventory-service
- **Session:** builder · **Depends on:** T06
- **Do:**
  - Add `ComponentEnvironment`, a JUnit extension that starts singleton `MongoDBContainer`
    (built with `.withReplicaSet()`) and `RedpandaContainer` plus the inventory-service
    image, all on one network.
  - Take the image tag from `-Dsut.version`, defaulting to the latest release. That's why
    this task doesn't need T04; T11 does.
  - Create the `orders.v1` and `inventory.v1` topics with AdminClient.
  - Wait on `/actuator/health`.
- **Done when:** a smoke spec gets a healthy response, and the environment starts once per run.

### T08: Inventory drivers and DSL
- **Session:** builder · **Depends on:** T07
- **Do:**
  - Add an HTTP driver for `/inventory/seed` and `GET /inventory`.
  - Add a Kafka driver that publishes `OrderPlaced` to `orders.v1` and observes
    `inventory.v1`, using one consumer per topic per run.
  - Add DSL methods `stock.seed`, `stock.confirmLevel`, `stock.confirmReserved`,
    `stock.confirmReservationFailed` and `orders.place` (Kafka form), each annotated
    with Allure `@Step`.
  - `confirm…` methods use bounded Awaitility polls.
- **Done when:** the DSL compiles, and no class under `dsl/` imports anything from a driver
  package other than the driver interfaces.

### T09: First four inventory specs (you author, builder makes executable)
- **Session:** builder · **Depends on:** T08
- **Do:** Write the four specs: sufficient stock reserves every line; any short line
  reserves nothing; unknown SKU fails reservation; duplicate `OrderPlaced` reserves once.
  You review every spec line.
- **Done when:** all four are green against the released inventory image. Running them
  against a deliberately broken build (for example, reserve always fails) turns them red.
  Record this in the PR.

### T10: Reviewer and red-check in spec-repo CI
- **Session:** builder · **Depends on:** T09
- **(you) first:** add an `ANTHROPIC_API_KEY` repository secret to the spec repo for the
  reviewer job.
- **Do:**
  - Add a GitHub Actions job that runs `claude -p` with the spec-reviewer checklist on
    every PR and posts its findings as a comment.
  - Add a red-check job that runs all specs against the latest released images. It
    requires every `@Pending` spec to fail and every other spec to pass. When a service
    release makes a pending spec pass, this job goes red on `main`; that's the signal to
    un-pend it (see T16).
  - Add a baseline check on the count and IDs of executed specs.
- **Done when:** a test PR with a vacuous `confirm…` gets flagged, and a `@Pending` spec
  that passes fails the build.

### T11: Wire component specs into service CI
- **Session:** implementer · **Depends on:** T04, T09
- **(you) first:** if the spec repo is private, add a read-only token (a fine-grained PAT
  or deploy key with contents:read on the spec repo) as a service-repo secret for the
  checkout.
- **Do:**
  - Add an `acceptance.version` file.
  - In each service's CI, after the image build, check out the spec repo at that version
    (read-only) and run that service's `@Component` specs against the `sha-` image.
  - **Gate only on specs that aren't `@Pending`.** Run the `@Pending` specs too, but only
    as information: the job summary lists any that now pass, and they never fail the
    build. Otherwise an implementer's fix would fail its own PR.
  - Add Renovate config to bump `acceptance.version` on new spec-repo tags.
- **Done when:** an inventory-service PR shows the component spec results (gating and
  pending listed separately), and a spec-repo tag produces a Renovate PR.

---

## Phase 3: Order specs and the first red specs

### T12: Order component environment and drivers
- **Session:** builder · **Depends on:** T08
- **Do:**
  - Add order-service to `ComponentEnvironment`.
  - Add an order HTTP driver that parses RFC 9457 problem details.
  - Add a fake inventory driver that listens on `orders.v1` and replies on `inventory.v1`
    as the spec scripts it (`stock.willReserve`, `stock.willReject`).
  - Add DSL `orders.create/addLine/place/confirmStatus/confirmRefused`.
- **Done when:** a smoke spec drives an order to CONFIRMED through the fake.

### T13: Order lifecycle and error-contract specs (you author)
- **Session:** builder · **Depends on:** T12
- **Do:**
  - Green specs: confirmed on reservation; duplicate outcome changes status once.
  - Red specs, each tagged `@Pending`: rejected order shows `INSUFFICIENT_STOCK` and the
    SKU; empty order refused with 422 `ORDER_EMPTY`; line on a placed order refused with
    409 `ORDER_NOT_DRAFT`; unknown order returns 404 `ORDER_NOT_FOUND`; bad request body
    returns 400 `VALIDATION_FAILED`.
- **Done when:** red-check passes (green specs pass, `@Pending` specs fail), and a spec
  release is tagged.

### T14: Implement the RFC 9457 error contract in order-service
- **Session:** implementer · **Depends on:** T13, and T11 merged with the new acceptance version
- **Do:**
  - Add domain exceptions (`OrderNotFoundException`, `OrderNotDraftException`,
    `EmptyOrderException`) to replace the bare JDK exceptions, and update the T03 unit
    tests to match.
  - Add one `@RestControllerAdvice` extending `ResponseEntityExceptionHandler` that maps
    each to a `ProblemDetail` with a `code` property.
  - Set `spring.mvc.problemdetails.enabled=true`.
- **Out of scope:** inventory-service. No spec drives its error contract yet; that becomes
  its own task once inventory error specs exist.
- **Done when:** the four error specs pass at the component tier (shown in the informational
  `@Pending` results from T11), and unit tests cover the mapping.

### T15: Store and expose the rejection reason
- **Session:** implementer · **Depends on:** T13
- **Do:**
  - inventory-service emits `reasonCode` (`INSUFFICIENT_STOCK` / `UNKNOWN_SKU`) and `sku` in
    `StockReservationFailed`. Keep the free-text `reason` for compatibility.
  - order-service stores both on the order and returns them from `GET /orders/{id}`.
- **Done when:** the rejection spec passes for both services' component tiers.

### T16: Un-pend the order specs
- **Session:** builder · **Depends on:** T14 and T15 released
- **Trigger:** the red-check going red on spec-repo `main` after those releases, because
  the pending specs now pass.
- **Do:** Remove `@Pending` from specs that now pass against the released images.
- **Done when:** red-check passes with no `@Pending` order specs left, and a spec release
  is tagged.

---

## Phase 4: Subsystem tier in SIT

### T17: Spec runner image
- **Session:** builder · **Depends on:** T09
- **Do:** Add a Dockerfile that packages the specs and runs `@Subsystem` specs with
  `-Dsut.env=sit`. Publish `ghcr.io/dafywinf/ddd-lab-acceptance:<version>` on spec-repo
  tags. Add `SitEnvironment`, which resolves service DNS from env vars.
- **Done when:** the image runs locally against `platform.yml` with env overrides.

### T18: PlaceOrderFlowSpec and subsystem drivers
- **Session:** builder · **Depends on:** T17, T12
- **Do:**
  - Add the subsystem variant of `orders.place`, which calls order-service REST instead
    of publishing to Kafka.
  - Write `PlaceOrderFlowSpec` (seed → place → CONFIRMED → levels).
  - Tag the shared specs `@Subsystem` where they apply.
- **Done when:** the specs pass against a locally running stack of both services.

### T19: PostSync Job in the deploy repo
- **Session:** deploy · **Depends on:** T17
- **Do:**
  - Add the Job as a template in `charts/spring-service`, annotated
    `argocd.argoproj.io/hook: PostSync` and
    `argocd.argoproj.io/hook-delete-policy: BeforeHookCreation`, running the runner image.
    Render it only when a values flag (for example `acceptance.enabled`) is on.
  - Turn the flag on in `environments/sit/order-service.yaml` and
    `environments/sit/inventory-service.yaml`, so a bump of either service runs the specs.
    It's a chart template because each SIT app renders this chart with a values file:
    nothing would deploy a Job placed in `environments/sit/`, and the infra app doesn't
    sync on image bumps.
  - Store Allure results (PVC, or push to Pages).
  - Have Renovate track the runner image tag (in the values the flag lives in).
- **Done when:** `helm template` renders the Job only with the flag on. A Renovate image
  bump syncs SIT, the Job runs green, and a deliberately failing spec marks the sync failed
  in Argo CD.

---

## Phase 5: Contracts, reliability and pruning

### T20: Contracts module (you approve)
- **Session:** builder · **Depends on:** T06, T15
- **Do:**
  - Add `contracts/` with JSON Schemas for `OrderPlaced`, `StockReserved` and
    `StockReservationFailed`, including the T15 fields.
  - CI registers them in a Testcontainers Redpanda with `BACKWARD` compatibility, and
    fails if a change breaks compatibility. The registry stores schemas and checks
    compatibility only.
  - Publish as its own artefact. This is the one artefact services compile against.
  - Kafka drivers validate every observed message against the schema.
- **Done when:** a breaking schema change fails CI, and an existing spec fails if a
  producer emits a non-conforming message.

### T21: Services adopt the contracts
- **Session:** implementer · **Depends on:** T20
- **Do:**
  - Depend on the contracts artefact.
  - Generate or validate the event records from it, and delete both copied `Events.java`
    files.
  - Validate inside the service with a JSON Schema validator library. Producers validate
    the payload before writing the outbox row; consumers validate before handling. Keep
    plain JSON on the wire with the existing `StringSerializer`/`StringDeserializer`. Don't
    use registry-aware serialisers: their magic-byte plus schema-ID prefix would break
    every consumer and the spec drivers.
  - Deploy session: the SIT `redpanda-create-topics` PostSync job (infra app) also
    registers the schemas.
- **Done when:** both services build from the shared contracts, a non-conforming event is
  rejected by a unit test on each side, messages on the wire are unchanged plain JSON, and
  SIT shows the subjects in Redpanda Console.

### T22: Reliability specs (you author)
- **Session:** builder · **Depends on:** T12, T20
- **Do:** Write as `@Pending`:
  - malformed `OrderPlaced` lands on `orders.v1.dlt`
  - an outcome for an unknown order lands on `inventory.v1.dlt`
  - a placed order is still published after a broker outage (pause the Redpanda
    container, then resume it)
- **Done when:** red-check passes with the three specs failing for the right reason.

### T23: Consumer retry, DLT and transactional idempotency
- **Session:** implementer · **Depends on:** T22, T21
- **Do:**
  - Configure `DefaultErrorHandler` with exponential back-off and a
    `DeadLetterPublishingRecoverer` to `<topic>.dlt`.
  - Mark deserialisation and schema failures (from T21's validation), and unknown or
    non-PLACED orders, as non-retryable.
  - In order-service, move the `processed_events` insert and the state change into one
    transaction.
  - Add a DLT message metric.
- **Done when:** the two DLT specs pass, and a unit or integration test proves a failed
  outcome isn't marked processed.

### T24: Outbox retry and park
- **Session:** implementer · **Depends on:** T22
- **Do:**
  - Add `attempts` and `nextAttemptAt` to outbox rows, with exponential back-off capped
    at 5 min.
  - After 10 attempts the row becomes `PARKED`, with a Prometheus counter.
  - Hold later messages for the same `aggregateId` while an earlier one is pending retry.
  - Add an index on `status` + `nextAttemptAt`.
- **Done when:** the broker-outage spec passes, and integration tests cover ordering and
  parking.

### T25: Prune superseded service tests
- **Session:** implementer · **Depends on:** T16, T23, T24
- **Do:** Delete service tests whose scenarios are now covered by green specs
  (`KafkaEndToEndTest`, the list tests, most of `HandleOrderPlacedTest`/`PlaceOrderTest`).
  Keep the transaction and outbox mechanism tests, the docs and metrics tests, and the
  unit tests.
- **Done when:** the service repo holds only unit, mechanism and operational tests, and
  the PR lists each deleted test with the spec that replaces it.
