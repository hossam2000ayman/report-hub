# Spec T0 — Walking skeleton

- **Release:** 1.0     **Status:** Approved (2026-12-05)
- **Traces to:** ADR-001, ADR-002, ADR-007 · NFR-01 (foundation) · `docs/test-strategy.md`

## 1. Goal
The smallest end-to-end app: the Vue page calls the Spring Boot API, the API talks to PostgreSQL through
Flyway, everything runs with one command and CI is green. No business features yet.

**Why first:** every later task plugs into this. Setup problems (build, Docker, CI, versions) are found
now, in a tiny codebase, not in the middle of F4.

## 2. Acceptance criteria
```gherkin
Scenario: Local development
  Given Docker is running
  When I run "docker compose -f infra/docker-compose.yml up -d" and "./gradlew bootRun" in backend/
  And "pnpm -C frontend dev"
  Then http://localhost:5173 shows "ReportHub" and "Backend: UP"
  And switching to Arabic changes the page to right-to-left

Scenario: One deployable
  When I run "docker compose -f infra/docker-compose.yml --profile app up --build"
  Then http://localhost:8080 serves the Vue page and /actuator/health returns {"status":"UP"}
  And opening http://localhost:8080/some/deep/link still loads the Vue page (SPA fallback)

Scenario: CI
  When I open a pull request
  Then GitHub Actions runs backend tests, frontend lint/test/build, the contract lint and the Docker build
  And all checks pass
```

## 3. What gets built

### T0.1 Backend scaffold (`backend/`)
- Gradle wrapper (Kotlin DSL) + `gradle/libs.versions.toml`; **latest Spring Boot 4.x GA** and libraries pinned at
  T0 time (checked on start.spring.io / Maven Central, not guessed).
- Java 25 toolchain; base package `dev.hossam.reporthub`; `ReportHubApplication`.
- Starters: web, validation, actuator, data-jpa, flyway (+ PostgreSQL driver), security (temporarily permits
  everything; real rules in F1), Spring Modulith.
- Empty module packages: `identity`, `sites`, `datasets`, `ingestion`, `analytics`, `reporting`, `audit`, `shared`
  (each with `package-info.java`).
- Profiles: `local` (Docker Postgres), `test`, `prod` (env vars only).
- Tests: `ModularityTests` (`ApplicationModules.verify()`), `ApplicationContextTests` with **Testcontainers
  PostgreSQL 17** (Flyway runs on a real DB).
- Spotless (Java formatting); `infra/docker-compose.yml` with `postgres:17` (password from `.env`, which is git-ignored;
  `.env.example` committed).

### T0.2 Frontend scaffold (`frontend/`)
- Vite + Vue 3 + TypeScript (strict, no `any`), Pinia, Vue Router, vue-i18n with `en.json` / `ar.json`;
  `<html dir>` follows the language; CSS logical properties only.
- ESLint + Prettier; Vitest + Vue Test Utils (one test: language switch sets `dir="rtl"`).
- `pnpm gen:api` → TS types from `api/openapi.yaml` (openapi-typescript); `pnpm lint:api` → Redocly lint of the contract.
- Home page: title, language switch, backend health from `/actuator/health` (Vite dev proxy to :8080).
- PrimeVue, Tailwind and ECharts are **not** added yet (added in the first task that needs them).

### T0.3 One deployable
- Multi-stage `Dockerfile`: Node stage builds the SPA → Gradle stage copies it into `static/` and builds the jar →
  JRE 25 runtime stage, non-root user, `-XX:MaxRAMPercentage=75`.
- Spring forwards non-API, non-file routes to `index.html` (Vue Router deep links).
- `infra/docker-compose.yml` profile `app` runs the image next to Postgres.

### T0.4 CI (`.github/workflows/ci.yml`)
- On pull request and push to `main`: backend `./gradlew build` (tests + Spotless check + Testcontainers),
  frontend `pnpm install --frozen-lockfile && pnpm lint && pnpm test && pnpm build`, `pnpm lint:api`, `docker build`.

## 4. Not in T0
Login, any business table or endpoint, PrimeVue/Tailwind/ECharts, deployment to Render (Phase 7).

## 5. Test plan
Backend: Modulith verify; context loads with Flyway on Testcontainers Postgres. Frontend: language switch test.
Contract: Redocly lint passes on `api/openapi.yaml`. Manual: the three Gherkin scenarios.

## 6. Learning goals
- Gradle version catalog; Spring Boot 4 starters; Testcontainers; Spring Modulith verify.
- Vite dev proxy; vue-i18n + RTL; generating TS types from OpenAPI.
- Multi-stage Docker builds; GitHub Actions basics.

## 7. Decisions to confirm
1. **Testcontainers in CI needs Docker** — GitHub's Ubuntu runners have it; locally Docker Desktop is running. ✔ no action.
2. **New dev dependencies** (explained here as `CLAUDE.md` requires): openapi-typescript (TS types from the contract),
   @redocly/cli (contract lint), Spotless (formatting), Testcontainers (real DB tests). openapi-typescript, Spotless
   and Testcontainers are already named in the architecture doc; @redocly/cli is new and fills the "contract lint"
   step in the test strategy (it's the standard OpenAPI linter, dev-only, not shipped in the app).
