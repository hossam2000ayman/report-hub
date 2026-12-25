# CLAUDE.md — ReportHub (P1)

Context for Claude Code. Read this first in every session.

## Product in one paragraph

Companies that run on Excel waste days every month collecting site spreadsheets and building management reports by
hand. ReportHub lets each site supervisor upload the monthly Excel/CSV file, validates every row against a template
(all-or-nothing), calculates KPIs automatically, and shows managers a live dashboard with threshold alerts and a
one-click Arabic/English PDF report. Files only: no live sensor/IoT integration in 1.0. The demo is a facilities company
monitoring temperature and humidity across 13 warehouses, plus a monthly branch-sales dataset to prove it's generic.

## Mode: easy learning mode (P1)

Portfolio + learning project. P1 is my first project, so you **show and explain**; you don't test me.
Later projects raise the level (P2 more hands-on, P3–P4 reviewer mode and drills).

- Do the step, then explain what you did and why in simple, direct words. Teach new concepts with a small example.
- For design decisions: give your recommendation with a one-line reason and the main alternative; I confirm, then we write the ADR.
- After each task, show the result and walk me through the important parts of the diff using `../02-senior-growth-track.md` §5, so I learn how a senior reviews.
- No quizzes, no checkpoint questions, no hidden-bug drills in P1.
- If I say "I'll write this part", let me, then review it kindly but honestly (severity · why · fix).
- Never commit or push without my explicit OK.

## Source-of-truth documents

| Need                                                    | File                                                        |
| ------------------------------------------------------- | ----------------------------------------------------------- |
| What & why: scope, stories (US-xx), rules (BR-xx), NFRs | `docs/01-business-requirements.md`                        |
| Technology choices + reasons, modules, data, API        | `docs/02-architecture.md`                                 |
| Decisions                                               | `docs/adr/` (template `000-template.md`)                |
| Feature specs (one per feature, before code)            | `docs/specs/` (template `_template.md`)                 |
| API contract (source of truth)                          | `api/openapi.yaml`                                        |
| API rules: errors, codes, paging, dates                 | `docs/api-conventions.md`                                 |
| Tables, rules in the DB, migration plan                 | `docs/data-model.md`                                      |
| What is tested where                                    | `docs/test-strategy.md`                                   |
| Security threats and mitigations                        | `docs/threat-model.md`                                    |
| Backlog                                                 | `docs/backlog.md`                                         |
| Session history                                         | `docs/session-log.md`                                     |
| Portfolio roadmap and tutor phases                      | `../README.md`, `../00-ai-native-sdlc-tutor-roadmap.md` |

If code would contradict these docs, stop and ask. When a decision changes, update the doc and add an ADR in the same commit/PR.

## Toolchain (pinned)

Java 25.0.1 · Gradle (Kotlin DSL, wrapper) · Node 24 LTS · pnpm 10 · Docker 29 / Compose v5 · PostgreSQL 17 (Docker, locally and in prod).
Spring Boot 4.x and library versions: pinned in `backend/gradle/libs.versions.toml` once scaffolded.

## Commands

> Verified: backend T0.1, frontend T0.2 (2026-12-05), Docker image T0.3 (2026-12-06).
> CI: `.github/workflows/ci.yml` runs backend, frontend, contract and Docker jobs on every PR (T0.4).

```bash
# one-time local setup (from repo root): create infra/.env (git-ignored), set DB_PASSWORD
cp infra/.env.example infra/.env
# local dependencies: PostgreSQL 17
docker compose -f infra/docker-compose.yml up -d --wait
# backend (from backend/) — tests need Docker running (Testcontainers)
./gradlew spotlessApply build    # format, compile, all tests
./gradlew bootRun                # app on :8080; Actuator on 127.0.0.1:8081 (profile "local", reads ../infra/.env)
# frontend (from repo root); first time: pnpm -C frontend install
pnpm -C frontend dev             # http://localhost:5173, proxies /api to :8080 and /actuator to 127.0.0.1:8081
pnpm -C frontend format          # Prettier
pnpm -C frontend lint            # oxlint + ESLint (auto-fix)
pnpm -C frontend test            # Vitest, once
pnpm -C frontend build           # type-check (vue-tsc) + production build
pnpm -C frontend lint:check && pnpm -C frontend format:check   # what CI runs (no auto-fix)
# API contract (after every change to api/openapi.yaml)
pnpm -C frontend lint:api        # Redocly lint of the contract
pnpm -C frontend gen:api         # regenerate frontend/src/api/schema.d.ts (commit it)
# one deployable (T0.3): Vue built into the Boot jar, image runs next to Postgres
docker compose -f infra/docker-compose.yml --profile app up --build   # http://localhost:8080
# E2E (H2): the image with the demo profile on an empty database (or one seeded before), then Playwright
# with the installed Google Chrome (no browser download); CI job "e2e" does the same
APP_PROFILE=demo DEMO_PASSWORD=<10+ chars> docker compose -f infra/docker-compose.yml --profile app up --build
E2E_PASSWORD=<same> pnpm -C frontend e2e
# production on this PC (ADR-010, docs/runbook.md): profile prod on 127.0.0.1:8088, public via Tailscale Funnel on port 8443
docker compose -f infra/docker-compose.prod.yml --env-file infra/.env.prod up -d --build
tailscale funnel --bg --https=8443 8088
# public demo on this PC (ADR-011): profile demo on 127.0.0.1:8089, public on port 443 (the main link)
docker compose -f infra/docker-compose.demo.yml --env-file infra/.env.demo up -d --build
tailscale funnel --bg 8089
```
On Windows, stopping `bootRun` or `pnpm dev` may leave the process running: free port 8080 / 5173 with
`Get-NetTCPConnection -LocalPort <port>` → `Stop-Process -Id <pid>`.

## How we work (AI-native SDLC)

1. **Spec first:** `docs/specs/F<n>-<name>.md` from the business doc, approved before code.
2. **Plan before code:** files, migrations, endpoints, tests; wait for my approval.
3. **Tests first** from the Gherkin + BR rules; test names include IDs (e.g. `BR02_rejectsWholeFileWhenOneRowInvalid`).
4. **Small changes:** one task per commit/PR (< 400 lines); messages reference IDs (`feat(ingestion): ... [F4/US-07]`).
5. **Contract-first API:** update `api/openapi.yaml`, regenerate the TS client, then implement.
6. **After each task:** format, lint, all tests green, then stop for my review.
7. **End of session:** append to `docs/session-log.md`, update the progress table in `../README.md`.

## Architecture rules

- Modular monolith; one Spring Boot app also serves the built Vue SPA (same origin).
- Modules: `identity`, `sites`, `datasets`, `ingestion`, `analytics`, `reporting`, `audit`, `shared`, and `demo`
  (demo data/mode only, `local`/`demo` profiles, nothing depends on it; ADR-009).
  Modules talk only via `application` services or events, never via each other's repositories; verified by a Spring Modulith test.
- Layers per module: `api` → `application` → `domain` ← `infra`. Business rules (validation, KPI math, severity) are pure functions in `domain` with unit tests.
- Base package: `dev.hossam.reporthub`.
- Errors: RFC 9457 `application/problem+json` with a stable `code`.
- Auth: Spring Security session cookie (HttpOnly, SameSite=Lax) + CSRF; sessions stored in Postgres (Spring Session JDBC, ADR-003); authorization checked on the server for every endpoint (BR-05).
- Excel parsing must stream (POI event/SAX API); never load a whole workbook into memory.
- All user-facing text in i18n files (`ar`, `en`); layouts use CSS logical properties so RTL works.

## Conventions

- Java: records for DTOs, constructor injection, `java.time` only, no Lombok.
- SQL: Flyway migrations `V<n>__<description>.sql`, forward-only; seed data separate from schema.
- TypeScript: strict mode, no `any`; API types generated from `api/openapi.yaml` only.
- Formatting: Spotless (Java), Prettier + ESLint (frontend); `.editorconfig` respected.

## Never

- Never commit secrets: `.env` files, keys, passwords, tokens. Use env vars and GitHub/hosting secrets.
- Never log passwords, tokens, uploaded file contents or personal data.
- Never use code, names or designs from my employer's projects.
- Never disable, skip or delete a failing test to make CI green; fix the cause or ask.
- Never mock the database in integration tests: repositories, KPI SQL and migrations are tested against real
  PostgreSQL with Testcontainers. Pure domain rules use fast unit tests without Spring or a DB.
- Never accept part of an uploaded file: validation is all-or-nothing (BR-02).
- Never mix refactoring and behavior changes in one commit; refactor only with tests green before and after.
- Never rewrite published git history (no force-push to `main`).
- Never add a significant dependency without explaining why (and an ADR if it shapes the architecture).
