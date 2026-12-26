# CLAUDE.md

Purpose: two Products in one deployable (ADR-019): **Shopping** (list, purchase rhythm, suggestions) and **Food** (hypothetical fridge, recipes).

Classification: Service/API (`REP-CLS-01`). Kotlin (ADR-002 learning exception); the other backends are Java.

Canonical commands: `./gradlew bootRun`, `./gradlew test`, `./gradlew build`; `docker build -t food-service .`. Tests need Docker (Testcontainers).

Governed by: `000_ENGINEERING_PLAYBOOK.md`, `020_REPOSITORY_STANDARD.md`; platform decisions in `engineering-ecosystem/docs/adr/` (ADR-012, ADR-013, ADR-016) and the project's ADR-019, ADR-022.

Constraints and hazards:

- Public repository — never commit secrets, internal hostnames, IPs or home-lab versions.
- Shopping and Food stay separable: own packages (`shopping`, `kitchen`) and Postgres schemas, no foreign keys across them; Food uses only `shopping.api` (`ArchitectureTest` enforces it).
- Every query is scoped by `identity_id`, which comes only from identity-service `/me` (`People`), never from the request. A foreign id must look like a missing one (404).
- Events (ADR-023): publish only through `Outbox` (same transaction as the change); consumers stay idempotent. Queues are defined in platform-infrastructure. "Delete with data" arrives as `identity.deleted` — there is no `/internal` endpoint any more.
- Prices are orientational (ADR-020): a person's own price (receipt or typed) wins over the kolkostruva.bg median; raw open data is never stored.
- Rules are pure and unit-tested (`Rhythm`, `Fridge`); change thresholds only with the Human's approval (W-018).
