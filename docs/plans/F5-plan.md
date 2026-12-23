# Plan F5: dashboard

- **Date:** 2026-12-23 · **Status:** Autopilot (plans by Claude, reviewed once at the end, before D1)
- **Spec:** `docs/specs/F5-dashboard.md` (Approved, D-1…D-7) · **Backlog:** F5.1, F5.2, F5.3 (≈ 18 h)
- **Branches:** stacked on `feat/F4.5-upload-screen`: `feat/F5.1-dashboard-api` → `feat/F5.2-demo-seed` →
  `feat/F5.3-dashboard-screen`
- **Production rules:** BR-05 in every SQL statement (`site_id = any(:sites)`), never only in the UI; numbers come
  from one roll-up rule (`KpiRollup`) so cards, trend, bars and the PDF (F6) can't disagree; the demo seed can never
  run in `prod`; inputs are bounded (36 months, at most 1,000 site ids).

## Module wiring (decided here)
- `analytics` reads `kpi_value` itself and asks the other modules through their application services:
  `TemplateQueries.find` (KPIs, assigned sites), `SiteQueries` (visible / active site ids, new id-only methods so no
  `sites.domain` type leaks), `CompanySettingsService.zone()` (BR-07).
- "Which sites have an active upload for month M?" belongs to `ingestion`, which already depends on `analytics`.
  Calling it directly would make a cycle, so it goes on the existing `analytics.application.UploadRows` port
  (`activeSites(templateId, month)`), implemented by `ingestion.infra.JdbcUploadRows` (same pattern as F4 D-3).
- The demo seeder is a new module `demo` (ADR-009): it only *uses* other modules' application services, and no
  module depends on it. Its beans exist only in the `local` and `demo` profiles.

## F5.1: dashboard API (`analytics`)

| Type | Job |
|---|---|
| `domain.KpiTotals` | `sumA`, `sumB`, `minA`, `maxA` of a group of stored values; `of(List<KpiResult>)`, `plus` |
| `domain.KpiRollup` | D-1, pure: `value(aggregation, totals)`. AVG `sumA / sumB`, PCT_OUTSIDE `sumA × 100 / sumB`, SUM / COUNT `sumA`, MIN `minA`, MAX `maxA`; scale 4 `HALF_UP` like `KpiAccumulator` |
| `domain.Period` | `from`/`to` rules shared with F6: required, `YYYY-MM`, `from ≤ to` (`FROM_AFTER_TO` on `from`), ≤ 36 months (`PERIOD_TOO_LONG` on `to`), `to` not after the current month (`FUTURE_MONTH`) |
| `domain.MissingUploads` | BR-13, pure: `currentMonth(instant, zone)`, `lastCompleteMonth(period, currentMonth)` = `min(to, current − 1)`, null before `from` |
| `domain.DashboardRepository` + `infra.JdbcDashboardRepository` | one `GROUPING SETS` query gives the per-KPI, per-KPI-month and per-KPI-site totals in one pass; alerts newest first `limit 200` + `count(*)`; all with `kpi_id = any(?) and site_id = any(?) and period_month between ? and ?` |
| `application.DashboardService` | `get(user, query)`: template (404), period, BR-05 effective sites (requested ∩ visible; non-admin asking for another site → 403 `SITE_NOT_ASSIGNED`; admin unknown id → 400 `UNKNOWN_ID` on `siteIds`), thresholds, cards / trend / bars with `Severity.of` on the rolled-up value (BR-06), alerts, missing. One read-only transaction. Returns a `Dashboard` record that F6 reuses |
| `api.DashboardController` | `GET /api/dashboard` (any signed-in role), JSON exactly as the contract |

Contract (spec §5): 401/404 on `GET /dashboard`, nullable `missing`, `totalAlerts`, `TrendPoint.severity`,
`KpiCard.threshold`; field codes `FROM_AFTER_TO`, `PERIOD_TOO_LONG`, `FUTURE_MONTH`, `UNKNOWN_ID` in
`api-conventions.md`.

Tests: unit (`KpiRollupTest`, `PeriodTest`, `MissingUploadsTest`), integration `DashboardTests` (values inserted
straight into `upload` / `kpi_value`, so each scenario is exact and fast), role-matrix rows.

## F5.2: demo seed (`demo` module, profiles `local` + `demo`)
- **Refactor first, its own commit:** `UploadService` reads rows from a `RowSource` (a file through the
  `SpreadsheetReader`, or rows given in memory). Behaviour unchanged, upload tests green before and after.
- `DemoSeeder` (`ApplicationRunner`): refuses to start if `prod` is active; does nothing if any site exists; builds
  the story of spec §6 with a fixed random seed and sends every site-month through `UploadService.acceptRows`
  (pass 1, lock, supersede, batch insert, KPIs, audit: the real path). Thresholds are inserted before the uploads so
  severities are computed on upload (spec: "inserted directly"; F7.1 switches this to `ThresholdService`).
- Demo users come from `identity.application.DemoAccounts` (bean only in `local`/`demo`): fixed password from
  `reporthub.demo.password`, `must_change_password = false`. The password lives in config, never in docs or code.
- Logs counts and time only.
- `performanceTest` Gradle task (tag `performance`, part of `check`): seeds the full demo set into the Testcontainers
  database and asserts `NFR01_dashboardOnSeededDataUnder200msServerSide` (24 months, all sites, warm); prints the
  `EXPLAIN ANALYZE` of the dashboard queries.

## F5.3: dashboard screen S-02
`echarts` + `vue-echarts` (ADR-006; only line, bar, grid, tooltip, legend, markLine, dataZoom). `DashboardView` at
`/` (replaces the placeholder home): filters in the URL (`templateId`, `from`, `to`, `siteIds`, `kpi`), defaults
(last template from local storage, 12 months to the last complete month in the company time zone, all sites),
cards with `SeverityTag`, KPI picker, trend and comparison charts with threshold lines (time left to right in both
languages, D-6), alerts panel ("Showing 200 of 512"), missing panel, skeletons / empty / error states, Latin digits
(D-7). Pure helpers (`dashboardQuery.ts`, `chartOptions.ts`, `formatNumber.ts`) carry most of the Vitest tests.
If the diff passes 400 lines, charts move to their own commit.
