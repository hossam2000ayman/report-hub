# Backlog — P1 ReportHub (Release 1.0)

- **Date:** 2026-12-05 (Session 4) · Source: business doc v0.2, ADR-001…007, data-model, openapi.yaml
- Each task = **one branch + one PR, < 400 lines**, named `feat/<task-id>-<short-name>`.
- Estimates are made **before** building; log **actuals** when each PR merges (senior habit: planning honesty).
- Order: dependencies first (F1 → F2 → F3 → F4), then F5 → F7 → F6. Risky parts get spikes/tests early.

## Definition of Done (every task)
1. Spec approved (feature's first task) and plan approved before code.
2. Tests written first; names carry IDs (`BR02_…`, `US08_…`); all tests green.
3. Spotless / ESLint / Prettier clean; Modulith verify passes.
4. `api/openapi.yaml` updated first if the API changed; TS client regenerated.
5. Walked through the diff with the review checklist (`../02-senior-growth-track.md` §5).
6. App runs locally and the change is checked in the browser in **Arabic and English** (UI tasks).
7. PR description links F/US/BR IDs; CI green; merged by me.
8. Docs updated: spec status, this backlog (actual hours), session log; ADR if a decision changed.

## T0 — Walking skeleton (first code) · spec: `docs/specs/T0-walking-skeleton.md`

| ID | Task | Est (h) | Actual | Status |
|---|---|---:|---:|---|
| T0.1 | Backend scaffold: Gradle Kotlin DSL + version catalog, Spring Boot 4 app, Actuator health, Flyway + PostgreSQL, Spotless, Modulith verify test, Testcontainers context test, `infra/docker-compose.yml` | 4 | | ✅ done |
| T0.2 | Frontend scaffold: Vite + Vue 3 + TS strict, Pinia, Router, vue-i18n (ar/en + `dir` switch), ESLint + Prettier, Vitest, openapi-typescript client generation + contract lint; home page shows backend health | 4 | | ✅ done |
| T0.3 | One deployable: frontend built into the Boot jar, SPA route fallback, multi-stage `Dockerfile`, `docker compose up` runs app + DB | 3 | | ✅ done |
| T0.4 | CI: GitHub Actions on PR — backend build/test, frontend lint/test/build, contract lint, Docker build | 2 | | ✅ done |

## F1 — Sign in & users (US-01, US-02, US-16 · BR-05, BR-09, BR-14)

| ID | Task | Est (h) | Actual | Status |
|---|---|---:|---:|---|
| F1.1a | V1 migration; `identity` domain (`User`, `Role`, email rules), repository, BCrypt, first-admin bootstrap (D-2); `shared` problem+json handler | 3 | | ✅ done (PRs #6, #7, #8) |
| F1.1b | V2 Spring Session JDBC; login / logout / `GET /me`; session fixation; absolute 8 h limit (D-4); CSRF cookie-to-header | 3 | | ✅ done (PRs #9, #10) |
| F1.2 | Role matrix (deny by default, `@PreAuthorize`), `PASSWORD_CHANGE_REQUIRED` + `PUT /me/password`, login rate limit (`TOO_MANY_ATTEMPTS`); role-by-endpoint tests | 5 | | ✅ done: PR #11 (1/3 role rules) + 2/3 temporary password + 3/3 rate limit |
| F1.3 | V3 audit log; users admin API (list paged / create / update / reset password), deactivate/role/site change ends sessions (BR-14, D-7), `SELF_CHANGE_NOT_ALLOWED` (D-6), audit entries (BR-09); read-only `GET /sites` (D-1) | 5 | | ✅ done: F1.3a audit + sites (read), F1.3b users admin |
| F1.4 | Frontend: S-01 sign-in, auth store, route guards, change-password page, AR/EN switch, app shell (RTL layout) | 6 | | ✅ done: sign-in, change password, app shell (PrimeVue 4.5, ADR-008) |
| F1.5 | Frontend: S-06 users list, create/edit dialog, role + site assignment | 5 | | ✅ done: users table, create/edit, reset password |

## F2 — Sites & company settings (US-03, US-17 · BR-05, BR-08) · spec: `docs/specs/F2-sites-and-company-settings.md`

| ID | Task | Est (h) | Actual | Status |
|---|---|---:|---:|---|
| F2.1 | Sites API (create, update/deactivate BR-08), `DUPLICATE` code; list filtered by access BR-05 extends F1.3's read-only `GET /sites` | 4 | | ✅ done: sites API + V4 checks |
| F2.2 | Company settings API + logo upload (PNG/JPEG ≤ 1 MB) | 3 | | ✅ done: company settings + logo |
| F2.3 | Frontend: S-05 sites, S-09 company settings | 5 | | ✅ done: sites + company settings screens |

## F3 — Dataset templates (US-04, US-05 · BR-11, BR-13) · spec: `docs/specs/F3-dataset-templates.md`

| ID | Task | Est (h) | Actual | Status |
|---|---|---:|---:|---|
| F3.1a | Migration V5; template domain (columns, KPIs, row limits, assigned sites) + definition validation + column-lock diff; unit tests (spec D-10) | 3 | | ✅ done: V5 + template domain rules |
| F3.1b | Templates API; column lock `TEMPLATE_LOCKED` (BR-11) with row lock; `TemplateKpisChanged` event; audit | 3 | | ✅ done: templates API, lock, event, audit |
| F3.2 | Download empty Excel template, AR/EN headers (US-05), streaming writer (SXSSF) | 3 | | ✅ done: empty Excel template (POI 6.0.1) |
| F3.3 | Frontend: S-04 templates list + editor (columns, KPIs, sites), locked state | 7 | | ✅ done: F3.3a list + downloads, F3.3b editor |

## F4 — Upload & validation (US-06…US-08 · BR-01…BR-04, BR-08, BR-10) — **risk #1** · spec: `docs/specs/F4-upload-and-validation.md`

| ID | Task | Est (h) | Actual | Status |
|---|---|---:|---:|---|
| F4.1 | Pure domain validators: header matching AR/EN (BR-03), row rules (types, required, min/max, BR-10 dates in month), collect **all** errors; unit tests only | 6 | | in review |
| F4.2 | Streaming parsers: POI SAX for `.xlsx` (first sheet), Commons CSV (UTF-8 ± BOM); limits 10 MB / 50k rows; zip-bomb guard; **10 MB file with `-Xmx384m` test** | 7 | | in review |
| F4.3a | Migrations V6–V7 (`kpi_value` with roll-up parts); analytics KPI accumulators + severity (domain); `KpiService`; `UploadRows` port (spec D-9) | 3 | | in review |
| F4.3b | Upload use case: two passes, supersede old (BR-01), batch insert rows, KPIs, audit; `POST /api/uploads` (201 / 422) | 4 | | in review |
| F4.4 | Uploads list (paged) + history API (US-08) | 3 | | in review |
| F4.5 | Frontend: S-03 upload (site/template/month, drag-drop, progress, full error list, history) | 6 | | in review |

## F5 — Dashboard (US-09…US-11 · BR-05, BR-13 · NFR-01) — **risk #3** · spec: `docs/specs/F5-dashboard.md`

| ID | Task | Est (h) | Actual | Status |
|---|---|---:|---:|---|
| F5.1 | Dashboard query service on `kpi_value` (cards, trend, by site, alerts, missing BR-13); `GET /api/dashboard`; site filter BR-05 | 6 | | ✅ done: F5.1a roll-up rules, F5.1b API |
| F5.2 | Demo seed: 13 warehouses, Climate + Branch Sales templates, 24 months, demo users (`local`/`demo` profiles) | 4 | | ✅ done: `demo` module (ADR-009), NFR-01 8 ms |
| F5.3 | Frontend: S-02 filters, KPI cards, ECharts trend + site comparison (RTL), alerts panel, missing uploads | 8 | | ✅ done: F5.3a screen, F5.3b charts |

## F7 — Thresholds & alerts (US-13, US-14 · BR-06, BR-12) · spec: `docs/specs/F7-thresholds-and-alerts.md`

| ID | Task | Est (h) | Actual | Status |
|---|---|---:|---:|---|
| F7.1 | Thresholds API; severity rule (BR-06, ABOVE/BELOW) in domain; recalculate stored severities on change (BR-12) | 4 | | ✅ done: thresholds API, one-statement re-mark |
| F7.2 | Frontend: S-08 thresholds; alert badges + list after upload | 5 | | ✅ done: S-08 + upload alert badges |

## F6 — PDF report (US-12 · NFR-03) — **risk #2** (de-risked by the Session 3B spike) · spec: `docs/specs/F6-pdf-report.md`

| ID | Task | Est (h) | Actual | Status |
|---|---|---:|---:|---|
| F6.1a | Report without charts: Thymeleaf template (AR/EN), OpenHTMLtoPDF + bundled Noto fonts, outlier table, throttle; `POST /api/reports` (spec D-6) | 5 | | ✅ done: PDF without charts (OpenHTMLtoPDF 1.4, bundled Noto) |
| F6.1b | JFreeChart SVG charts (spike rules), memory/time check with `-Xmx384m` | 3 | | ✅ done: Batik SVG charts (not JFreeSVG, GPL); 10 pages, 2.8 s, ~105 MB of 384 MB |
| F6.2 | Frontend: S-07 report form (language, period, sites) + download | 3 | | ✅ done: S-07 + Export PDF from the dashboard |

## After the features (Phases 6–8)

| ID | Task | Est (h) | Status |
|---|---|---:|---|
| H1 | `/security-review` + fixes | 3 | ✅ done: 4 zip-reader DoS fixes (5 review rounds), 1 MB body cap, report snapshot |
| H2 | Playwright E2E: 2 flows (valid upload → dashboard → PDF; invalid upload → errors) | 4 | ✅ done: real image + demo data, CI job |
| H3 | Demo mode: demo login banner, nightly reset, no real emails (NFR-06) | 3 | ✅ done: banner, guard, nightly reset, admin secret |
| H4 | Accessibility + RTL pass; Lighthouse ≥ 85; performance budget measured | 3 | ✅ done: axe AR/EN in E2E, mobile Lighthouse 85–99 ([results](spikes/H4-a11y-performance-results.md)) |
| D1 | Deploy: self-hosted with Docker Compose + Tailscale Funnel (ADR-010 replaced Neon + Render), health check, runbook | 4 | ✅ done: production on port 8443 |
| D3 | Public demo beside production (ADR-011); fix: the public host name was refused with 403 | — | ✅ done: https://reporthub.tail2a0494.ts.net |
| S1 | README, screenshots/GIF, 60–90 s demo video, case study | 4 | ✅ done: `frontend/showcase/`, [case study](case-study.md) |
| R1 | Release 1.0.0: versions, domain coverage check, GitHub release | — | ✅ done |
| D4 | Hosted demo on SnapDeploy + Neon (ADR-012), so it works with the PC off | — | ✅ done: https://reporthub-demo-0ea9b.containers.snapdeploy.app; open checks: client address, reset after a day asleep ([plan](plans/D4-plan.md)) |

## Totals and the honest timeline

| Part | Estimate (h) | Actual (h) |
|---|---:|---:|
| T0 | 13 | 6 |
| F1–F7 | 122 | |
| Phases 6–8 | 21 | |
| **Total** | **156** | |

Actual hours were logged only for T0, so the other rows stay empty.

T0 actual was logged as one total (6 h for T0.1–T0.4), not per task. It ran **54 % under** the
estimate because Claude wrote the scaffolding; F1+ has more review and hand-written parts, so don't
scale the whole plan down from this one data point. Re-check after F2 as planned.

At **10–12 h/week** this is **~13–16 weeks**. The portfolio README planned **3–4 weeks** for P1. The gap is
real: the original size didn't include Session 1's additions (company settings, user management, column
locking), the role-by-endpoint tests, or the senior deliverables.

**Decision (2026-12-05): keep the full 1.0 scope and accept ~3 months (target: P1 live by mid-March 2027).**
Re-check after F2 using estimate vs actual; if actuals run > 25 % over, revisit scope then.
