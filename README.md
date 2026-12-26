# food-service

## 1. Purpose and responsibility

Two Products in one deployable, kept apart inside so Shopping can move to its own service later (ADR-019):

- **Shopping** — a shopping list that remembers every product a person bought, learns how often they buy it (median of the last 10 gaps between purchase days, from the second purchase on) and suggests it when it is due. Each product has an orientational price: the person's own (last receipt, or typed in) or the kolkostruva.bg median of its category; a tick becomes an estimated expense in Finance.
- **Food** — a hypothetical fridge (what is probably at home, estimated by rules from purchases; labelled "AI") and recipes whose ingredients show as at home or missing.

Product logic first proven in `pantry-planner`, rewritten.

## 2. Repository classification

**Service/API** (`REP-CLS-01`).

## 3. Technology/runtime prerequisites

Kotlin 2.5, Java 25, Spring Boot 4.2, Gradle (wrapper included), PostgreSQL 18+ (`uuidv7()`), RabbitMQ 4. Docker for tests (Testcontainers) and the image.

## 4. Local setup

```
./gradlew build
```

## 5. How to run the primary workload

```
SPRING_DATASOURCE_URL=jdbc:postgresql://localhost:5432/food \
SPRING_DATASOURCE_USERNAME=food SPRING_DATASOURCE_PASSWORD=... \
SPRING_SECURITY_OAUTH2_RESOURCESERVER_JWT_ISSUER_URI=http://auth.localhost/application/o/platform-web/ \
SPRING_SECURITY_OAUTH2_RESOURCESERVER_JWT_JWK_SET_URI=http://auth.localhost/application/o/platform-web/jwks/ \
SPRING_SECURITY_OAUTH2_RESOURCESERVER_JWT_AUDIENCES=platform-web \
SPRING_RABBITMQ_HOST=localhost SPRING_RABBITMQ_USERNAME=food SPRING_RABBITMQ_PASSWORD=... \
IDENTITY_SERVICE_URL=http://localhost:8081 \
./gradlew bootRun   # http://localhost:8080
```

## 6. Canonical commands

| Command | Status |
|---|---|
| `setup` | `./gradlew build -x test` |
| `run` | `./gradlew bootRun` |
| `lint` | N/A — compiler warnings only until a linter is chosen |
| `test` | `./gradlew test` (needs Docker) |
| `build` | `./gradlew bootJar` |
| `package` | `docker build -t food-service .` |
| `validate` | `./gradlew build` |

## 7. Configuration contract

Environment only: `SPRING_DATASOURCE_URL`, `SPRING_DATASOURCE_USERNAME`, `SPRING_DATASOURCE_PASSWORD`, `SPRING_SECURITY_OAUTH2_RESOURCESERVER_JWT_ISSUER_URI`, `..._JWK_SET_URI`, `..._AUDIENCES`; `SPRING_RABBITMQ_*`; `IDENTITY_SERVICE_URL` (default `http://identity-service`); `KOLKOSTRUVA_URL` (default `https://kolkostruva.bg/opendata_files/{date}.zip`, read nightly at 03:30 and at start when empty). Days are counted in `Europe/Sofia` (`food.zone`). No secrets in the repository or the image; cluster values come from `platform-infrastructure`.

## 8. Main system boundaries and owned interfaces

Every call needs an Authentik access token (validated here too); the caller's `identityId` comes from identity-service `/me`, cached 60 s, so a blocked person is refused (403) within a minute.

| Endpoint | Answer |
|---|---|
| `GET /shopping` | `{list, suggested, known}`; each item has `rhythmDays`, `daysSince`, `reason` (`DUE` / `SOON`) |
| `POST /shopping/items` `{name, note?}` | adds the product or puts the known one back on the list (one product per name) |
| `POST /shopping/items/{id}/bought` \| `/remove` \| `/snooze` | purchase recorded and off the list \| off the list, no purchase \| no suggestion for a day |
| `GET /kitchen` | `{fridge, recipes}`; fridge levels `PLENTY` / `LITTLE` / `OUT`, ingredients with `have` and `onList` |
| `POST /kitchen/recipes`, `PUT` / `DELETE /kitchen/recipes/{id}` | recipes `{name, ingredients: [{name, amount?}]}` |
| `POST /kitchen/recipes/{id}/shop` | puts missing ingredients on the shopping list (count as at home for 2 days once bought) |
| `POST /kitchen/recipes/{id}/cooked` | each ingredient one level down in the fridge until bought again |
| `GET /shopping/items/{id}/price` | the price now and up to 3 kolkostruva categories the name could be (`{category, sample, median}`) |
| `PUT /shopping/items/{id}/price` `{category?, amount?}` | another category, the person's own price, or both empty = back to the name match |
| `GET /actuator/health/{liveness,readiness}` | probes, no token |

Events (ADR-023): publishes `shopping.purchase.recorded.v1` (exchange `shopping`, through the outbox) on every tick and `shopping.nudge.ready.v1` at 07:30 ("Time to buy: …" from the person's rhythm, once a day); consumes `finance.receipt.confirmed.v1` (queue `food.receipt-confirmed`: matched lines become the person's prices) and `identity.deleted.v1` (`food.identity-deleted`: all data of that person).

Reached through `api-gateway` (`/api/food/**`). Owns the `food` database: schemas `shopping` and `kitchen` (Flyway, `src/main/resources/db/migration`).

## 9. Relevant architecture / ADR documentation

ADR-019 (Shopping + Food in food-service), ADR-020 (orientational prices), ADR-022 (nudges inside each service — not built yet), ADR-023 (events), [ADR-012](https://github.com/Travel-Lifestyle-Platform/engineering-ecosystem/blob/main/docs/adr/ADR-012-platform-identity-domain-boundary.md), [ADR-013](https://github.com/Travel-Lifestyle-Platform/engineering-ecosystem/blob/main/docs/adr/ADR-013-gateway-identity-authentication-clarification.md). Repository-local ADRs: [`docs/adr/`](docs/adr/).

## 10. Deployment or publication entry point

CI ([`.github/workflows/ci.yml`](.github/workflows/ci.yml)) tests, builds, scans (Trivy) and pushes `ghcr.io/travel-lifestyle-platform/food-service:<sha>` on `main`. The image carries a JDK 25 AOT cache made at build time (start ≈ 0.8 s). Clusters pull it via `platform-infrastructure` overlays.

## 11. Operational/runbook entry point

`platform-infrastructure/docs/runbooks/`. Readiness: `GET /actuator/health/readiness`.

## 12. Known repository-specific standards and deviations

Kotlin instead of Java (ADR-002 learning exception). Not yet: household sharing, recipe import.
