# CLAUDE.md

Guidance for Claude Code sessions in the service repo (`ddd-microservices-lab`). Each service also has its own
`CLAUDE.md` with service detail: [order-service](order-service/CLAUDE.md), [inventory-service](inventory-service/CLAUDE.md).

## Your role: implementer

This repo is worked on by the **implementer** role in the ATDD restructure. Read
[docs/atdd/design.md](docs/atdd/design.md) for the why and [docs/atdd/tasks.md](docs/atdd/tasks.md) for the work.

- **You change service code and service tests**: `order-service/`, `inventory-service/`, their CI workflows under
  `.github/`, and docs here.
- **You never change specs.** Acceptance specs live in `ddd-microservices-lab-acceptance` (the spec repo). You may
  read a checkout of it at the version pinned in `acceptance.version`, but never edit, commit to or push to it.
- **Your job is to make the listed failing specs pass** by changing the service, not the spec, and not by weakening a
  test here to match.
- **If a spec looks wrong** (it asserts something the design doesn't ask for, contradicts another spec, or can't
  pass without breaking a documented rule), **stop and explain why**. Don't work around it.
- **One task, one branch, one PR.** Branch `atdd/tNN-<short-name>`. The PR description lists each "Done when" check
  and how you verified it. If the task conflicts with the code you find, stop and explain rather than improvising.

## Git and releases

- Never push to `main`; push a branch and open a PR. GitHub enforces this with a ruleset on `main`.
- Conventional Commits: `<type>(<scope>): <description>`.
- **The PR title decides releases.** On merge to `main`, a title starting `feat:` or `fix:` releases every service the
  PR changed: a version, a GitHub Release and an image, which Renovate then rolls out to SIT. Use `test:`, `docs:`,
  `ci:`, `chore:` or `refactor:` for changes that shouldn't release.

## Commands

From a service directory:

```bash
mvn test                      # all tests; needs Docker (Testcontainers), not the platform
mvn test -Dtest=OrderTest     # one class
mvn spring-boot:run           # needs the platform running
```

From the repo root:

```bash
docker compose -f platform/platform.yml up -d     # Mongo (host 27018), Redpanda (9092), consoles, monitoring
docker compose -f platform/platform.yml down -v   # stop and wipe
```

## Tests in this repo

- **Unit** tests sit next to the domain (`.../domain/*Test`): plain JUnit, no Spring, fast. Add one for every new
  domain rule.
- **Integration** tests implement `SharedContainers` (one Mongo replica set and one Redpanda per test run, via
  `@ServiceConnection`) and carry `@DirtiesContext`. Don't add per-class containers, `@DynamicPropertySource` or
  `Thread.sleep` waits. `TestImages` is the only place image names live.
- **Operational** tests: `ApiDocumentationTest`, `PrometheusMetricsTest`.
- **Acceptance specs in CI** (T11): after the image build, each service's CI checks out the spec repo at the tag in
  `acceptance.version` and runs that service's component specs against the `sha-` image. Specs that aren't
  `@Pending` gate the build; `@Pending` ones run for information, and the job summary lists which pass. To run the
  same locally: `mvn package -DskipTests`, `docker build -f docker/Dockerfile -t ghcr.io/dafywinf/<service>:sha-local .`,
  then in a read-only checkout of the spec repo `mvn verify -Dsut.tier=component -Dsut.service=<service>
  -Dsut.version=sha-local -DexcludedGroups=pending` (or `-Dgroups=pending`). Renovate bumps `acceptance.version`.
- **Allure is the common language** for every test here and every acceptance spec. Allure records each test
  automatically. Label every new test class with `@Epic`/`@Feature` and each test with `@Story`, reusing the existing
  epic names ("Order Management", "Inventory Management", "Observability"), so the reports group by behaviour.
  Longer scenarios also get `@Description` and `@Step` helpers, as `KafkaEndToEndTest` does.
- **Allure names must match exactly.** Allure groups by the exact string, so a different case or wording splits one
  behaviour into two entries in the reports. Follow the spec repo's style: `@Epic` and `@Feature` in Title Case
  ("Inventory Management", "Stock Queries"), `@Story` in sentence case ("Look up stock by SKU"), keeping acronyms and
  names as written (SKU, REST, JVM, Swagger UI). When a test covers the same behaviour as an acceptance spec, copy the
  spec's `@Epic`, `@Feature` and `@Story` names character for character.

## Stack

Java 25, Spring Boot 4.2, Maven (one project per service, no parent POM), Spring Data MongoDB, Spring Kafka on
Redpanda. Jackson 3 (`tools.jackson`), not 2. The Mongo URI key is `spring.mongodb.uri`
(`spring.data.mongodb.uri` is removed in Boot 4 and silently ignored).
