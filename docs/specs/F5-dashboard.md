# Spec F5 — Dashboard

- **Release:** 1.0     **Status:** Approved (2026-12-18; decisions approved in advance as recommended)
- **Traces to:** G-1, G-3, G-4 · US-09, US-10, US-11, US-14 (badges) · BR-05, BR-06, BR-07, BR-13 · NFR-01, NFR-03,
  NFR-05, NFR-06 · S-02 · ADR-004, ADR-006
- **Sources:** business doc v0.2 §5 F5 + S-02 sketch, data-model (`kpi_value`, `template_site`), api-conventions,
  `api/openapi.yaml` (dashboard), threat model (Information disclosure: unassigned sites), spike S3B (dashboard
  0.3 ms on `kpi_value`), backlog F5.1–F5.3
- **Depends on:** F4.3a (`kpi_value` with roll-up parts), F3 (`template_site`), F2 (company time zone), F1.4 (app shell)

## 1. Goal
A manager picks a template, a period and sites, and in under 2 seconds sees KPI cards, a monthly trend, a site
comparison, the alerts and the sites that haven't uploaded last month, all limited to the sites they may see.

## 2. User stories & acceptance criteria

### Stories (from the business doc)
- **US-09** As a viewer, I see KPI cards (e.g., avg temperature, % readings above threshold) for a chosen dataset,
  period and site(s).
- **US-10** As a viewer, I see a trend chart per month and a site comparison chart; I can filter by site, period and dataset.
- **US-11** As a viewer, I see which assigned sites haven't uploaded for the last **complete** month in the chosen
  period ("missing uploads", BR-13).
- **US-14** (part) Alert badges on the dashboard. The alert list after an upload and the thresholds page are F7.

The business doc has no Gherkin for F5; everything below is added in this spec.

### Gherkin
```gherkin
Feature: KPI cards (US-09)

  Scenario: Cards roll up exactly across sites and months
    Given WH-01 has 3,000 readings averaging 20.0 °C in 2026-10
    And WH-02 has 1,000 readings averaging 30.0 °C in 2026-10
    When the viewer opens Climate for 2026-10 with both sites
    Then "Avg temperature" shows 22.5 °C (weighted by readings, not (20 + 30) / 2 = 25)

  Scenario: Card severity uses the KPI's threshold on the rolled-up value
    Given "Avg temperature" has threshold ABOVE warning 25, critical 30
    When the rolled-up value is 26.1
    Then the card shows 26.1 °C with a WARNING badge

  Scenario: No data in the period
    When the viewer picks a period with no uploads
    Then each card shows "No data" and the charts show an empty state

Feature: Trend and site comparison (US-10)

  Scenario: Trend per month
    When the viewer picks Climate, 2025-11 → 2026-10, all sites, KPI "Avg temperature"
    Then the trend has one point per month that has data (gaps for months without data)

  Scenario: Site comparison
    Then the comparison chart has one bar per site with data in the period, coloured by severity

  Scenario: Filters are in the URL
    When the viewer changes the filters
    Then the URL query changes, and opening that URL shows the same dashboard (if they may see those sites)

Feature: Missing uploads (US-11, BR-13)

  Scenario: Last complete month
    Given today is 2026-11-05 in Africa/Cairo and the period is 2026-01 → 2026-11
    Then "missing" is about 2026-10 (2026-11 isn't complete yet)
    And it lists the active sites assigned to Climate with no active upload for 2026-10

  Scenario: Deactivated and unassigned sites are never "missing"
    Given WH-07 is deactivated and WH-14 isn't assigned to Climate
    Then neither appears in "missing", even without uploads

  Scenario: Period with no complete month
    Given today is 2026-11-05 and the period is 2026-11 → 2026-11
    Then "missing" is null and the panel says "No complete month in this period"

Feature: Site access (BR-05)

  Scenario: Viewer sees only assigned sites
    Given "nour" is a Viewer assigned to WH-01 and WH-02
    When she opens the dashboard with no site filter
    Then cards, trend, comparison, alerts and missing use WH-01 and WH-02 only

  Scenario: Asking for an unassigned site
    When nour requests siteIds = [WH-05]
    Then 403 "SITE_NOT_ASSIGNED"

  Scenario Outline: Who may open the dashboard
    When <who> calls GET /api/dashboard
    Then the answer is <status>
    Examples:
      | who       | status |
      | anonymous | 401    |
      | VIEWER    | 200    |
      | UPLOADER  | 200    |
      | ADMIN     | 200    |

Feature: Speed (NFR-01)

  Scenario: Dashboard under 2 seconds on the full demo data
    Given the demo seed (13 sites × 24 months × ~3,000 rows, ~936,000 rows)
    When the dashboard loads 24 months for all sites
    Then the API answers in well under 2 s (target < 200 ms on the server) and the page is usable in < 2 s
```

### Other edge cases covered
| Case | Behaviour |
|---|---|
| `from` after `to` | 400 `VALIDATION_FAILED` on `from` |
| Period longer than 36 months | 400 `PERIOD_TOO_LONG` (D-3) |
| `to` in the future (company time zone) | 400 `FUTURE_MONTH` (same rule as F4 D-6) |
| Missing or unknown `templateId` | 400 / 404 `NOT_FOUND` |
| Non-admin with no assigned sites | 200 with empty data; the page says "You have no sites yet. Ask your admin." |
| `siteIds` with an unknown id (admin) | 400 `VALIDATION_FAILED` on `siteIds` |
| Deactivated sites | Included in cards, trend, comparison and alerts (their history is real, BR-08); never in "missing" |
| Sites that were unassigned from the template later | Their past data still counts; they aren't "missing" |
| A KPI added later (F3 D-2) | Values exist for every stored month after the recalculation, so the trend is complete |
| KPI with no threshold | Severity `OK`, no badge colour |
| MIN / MAX roll-up | Min of mins / max of maxes |
| SUM / COUNT roll-up | Sum of the monthly values |
| AVG / PCT_OUTSIDE roll-up | Sum of `part_a` ÷ sum of `part_b` (D-1) |
| Number of alerts | Newest first; at most 200 in the response plus `totalAlerts` (D-4) |
| Many KPIs on one template | Cards wrap; charts show one KPI at a time (KPI picker, D-5) |
| Long site names in Arabic in the comparison chart | Labels truncated with the full name in the tooltip |

## 3. Business rules

| Rule | Where it is enforced |
|---|---|
| **BR-05** site filter | `analytics.application.DashboardService`: effective sites = requested ∩ visible (ADMIN: all). A requested site outside the visible set → 403 `SITE_NOT_ASSIGNED` (unknown ids give the same answer to non-admins). Every query has `site_id = any(:sites)`; nothing is filtered only in the UI. |
| **BR-06** severity | Monthly `kpi_value.severity` (F4/F7) for alerts and per-month points; cards and site bars apply `analytics.domain.Severity.of(rolledUpValue, threshold)` to the rolled-up value. |
| **BR-07** months | `YearMonth` in and out; "current month" and "complete" use the company time zone (`CompanySettingsService.zone()`) and the `Clock` bean. |
| **BR-13** missing | `analytics.domain.MissingUploads.lastCompleteMonth(from, to, today)` (pure): `min(to, currentMonth − 1)`, null if before `from`. Then SQL: active sites in `template_site` for the template, ∩ effective sites, minus sites with an `ACTIVE` upload for that month. Sites come from `sites`, assignments from `datasets`, uploads from `ingestion`, each through its `application` service (no cross-module repository). |
| **Exact roll-ups** (D-1) | `analytics.domain.KpiRollup.combine(aggregation, parts)` (pure) used for cards (all sites × months), trend points (per month) and site bars (per site). |
| **NFR-01** speed | Only `kpi_value` is read (≈ 1,560 rows for the full demo); indexes `(kpi_id, period_month)` and the alerts partial index from V7. Four small queries in one read-only transaction. A timed integration test on the seeded data asserts the server time. |

## 4. UX

### S-02 Dashboard (`/`, every signed-in role)
Layout follows the business doc sketch:
```
[Template ▾]  [From 2025-11 ▾ → To 2026-10 ▾]  [Sites: All ▾]                 [AR|EN]  [Export PDF]
┌ Avg Temp ┐ ┌ Max Temp ┐ ┌ % > 30°C ┐ ┌ Avg Humidity ┐      Alerts (3)            Missing uploads (2026-10)
│ 24.6 °C  │ │ 37.1 °C  │ │  8.4 % ▲ │ │   61 %       │      ● WH-07 critical      WH-11, WH-12
└──────────┘ └──────────┘ └──────────┘ └──────────────┘      ● WH-02 warning
KPI: [Avg temperature ▾]
[ Trend: by month ───────╱╲──── ]   [ Sites compared: bar chart ]
```
- **Defaults:** the last template used (local storage), else the first; period = the 12 months ending at the last
  complete month; all visible sites. All filters live in the URL query (shareable, back button works).
- **Cards:** KPI name, value with unit, severity badge (colour + icon + text, never colour alone), "No data" state.
- **KPI picker** for the two charts (default: the first KPI). Threshold lines drawn on both charts when set.
- **Alerts panel:** severity, site, KPI, month, value; newest first; "Showing 200 of 512" when capped.
- **Missing uploads panel:** month + site names; "All sites uploaded" when empty; "No complete month in this period".
- **Export PDF** button goes to F6's report form pre-filled with these filters (F6.2).
- States: loading skeletons for cards and charts · empty (no templates / no data / no sites) · error banner · data.
- Tablet (NFR-05): cards wrap; charts stack below each other under 1024 px.
- ECharts via `vue-echarts`, importing only `LineChart`, `BarChart`, grid, tooltip, legend, markLine, dataZoom (ADR-006).
- PrimeVue: `Select`, `MultiSelect`, `DatePicker` (month), `Card`, `Skeleton`, `Tag`, `Message`.

### RTL and numbers
- Layout mirrors in Arabic (logical properties); charts keep **time flowing left to right** in both languages (D-6).
- Numbers use Latin digits in both languages (`Intl.NumberFormat('ar-EG-u-nu-latn')`), same as the uploaded data
  and the PDF (D-7). Value + unit wrapped in `dir="ltr"`.

### Copy (en / ar)
| Key | English | العربية |
|---|---|---|
| `dashboard.title` | Dashboard | لوحة المؤشرات |
| `dashboard.period` | Period | الفترة |
| `dashboard.allSites` | All sites | كل المواقع |
| `dashboard.noData` | No data | لا توجد بيانات |
| `dashboard.trend` | Trend by month | الاتجاه الشهري |
| `dashboard.bySite` | Sites compared | مقارنة المواقع |
| `dashboard.alerts` | Alerts | التنبيهات |
| `dashboard.alertsCapped` | Showing {shown} of {total} | عرض {shown} من {total} |
| `dashboard.missing` | Missing uploads ({month}) | ملفات ناقصة ({month}) |
| `dashboard.allUploaded` | All sites uploaded | كل المواقع رفعت ملفاتها |
| `dashboard.noCompleteMonth` | No complete month in this period | لا يوجد شهر مكتمل في هذه الفترة |
| `dashboard.noSites` | You have no sites yet. Ask your admin. | ليس لديك مواقع بعد. تواصل مع المدير. |
| `severity.OK` / `WARNING` / `CRITICAL` | OK / Warning / Critical | طبيعي / تحذير / حرج |
| `errors.PERIOD_TOO_LONG` | Choose a period of 36 months or less. | اختر فترة لا تزيد عن 36 شهراً. |

## 5. API changes (update `api/openapi.yaml` first, then `pnpm -C frontend gen:api`)

| Change | Why |
|---|---|
| `GET /dashboard`: add `401`, `404` (template); `403` = `SITE_NOT_ASSIGNED`; `400` codes `PERIOD_TOO_LONG`, `FUTURE_MONTH` | §2 |
| `Dashboard.missing`: nullable (`oneOf [object, null]`) | Period with no complete month |
| `Dashboard`: add `totalAlerts` | D-4 |
| `TrendPoint`, `SiteValue`: add `severity` to `TrendPoint` (rolled-up per month) | Coloured points |
| `KpiCard`: add `threshold` (`ThresholdInput` or null) | Threshold lines on charts without a second call |
| `api-conventions.md`: field codes `PERIOD_TOO_LONG`, `FUTURE_MONTH` | Stable codes |

Role matrix: `GET /dashboard` → anonymous 401; VIEWER / UPLOADER: visible sites; ADMIN: all.

## 6. Data changes

No new migration: F5 reads `kpi_value` (V7, with the roll-up parts from D-1), `upload`, `template_site`, `site`.

### Demo seed (F5.2, profiles `local` and `demo` only)
- **Sites:** 13 warehouses `WH-01 … WH-13` (Cairo, Giza, Alexandria, 10th of Ramadan…) and 5 branches `BR-01 … BR-05`.
- **Templates:** Climate (date, temperature, humidity; KPIs avg/max temp, % > 30 °C, avg humidity, % humidity < 30)
  for the warehouses; Branch Sales (date, invoices, revenue, returns; KPIs sum revenue, sum invoices, % returns > 0)
  for the branches.
- **Thresholds** for a few KPIs so the demo shows alerts (inserted directly; F7's API manages them later).
- **Data:** 24 months ending last complete month; ~3,000 readings per warehouse-month (≈ 936,000 rows), daily rows for
  branches. Fixed random seed, so every reset gives the same numbers. A story is built in: summer heat waves raise
  WH-07 and WH-02; WH-11 and WH-12 have no upload last month (missing); one month of WH-03 has two versions.
- **Users:** `admin@demo.reporthub.dev`, `uploader@…` (WH-03), `viewer@…` (all warehouses); known demo passwords,
  `must_change_password = false`. The password values live in seed config, not in code docs.
- **How (D-2):** a `DemoSeeder` (Java, runs only if the DB has no sites, refuses to run in `prod`) feeds generated
  rows through the same upload use case as real files (skipping the file parse), so KPIs and severities are computed
  by the real code. Time budget: < 2 minutes on first start; logged with row counts.

## 7. Tasks (each ≤ 1 PR, < 400 lines; backlog IDs)

- [ ] **F5.1** `analytics`: `KpiRollup`, `MissingUploads` (pure, unit tests); `DashboardService` + queries; `GET /api/dashboard`;
  BR-05 site filter; contract update. Integration tests on Testcontainers + role matrix.
- [ ] **F5.2** Demo seed (`DemoSeeder`, profiles, data story, thresholds, users) + the NFR-01 timed test on seeded data.
- [ ] **F5.3** Frontend S-02: filters in the URL, cards, ECharts trend + comparison (RTL, threshold lines), alerts and
  missing panels, states, AR/EN. Adds `echarts` + `vue-echarts` (ADR-006). Vitest. If the plan shows > 400 lines,
  split cards/filters and charts.

Order: F5.1 → F5.2 → F5.3 (F5.2 can go first if the demo data is wanted earlier).

## 8. Test plan

| Level | Tests (names carry IDs) |
|---|---|
| **Unit (domain, no Spring)** | `US09_avgRollupIsWeightedByCount`, `US09_pctOutsideRollupUsesCounts`, `US09_minMaxSumCountRollups`, `US09_noPartsMeansNoValue`, `BR13_lastCompleteMonthIsBeforeCurrentMonth`, `BR13_noCompleteMonthInPeriodIsNull`, `BR07_currentMonthUsesCompanyTimeZone` (fixed clock at 2026-10-31 23:30 UTC = 2026-11-01 in Cairo), `BR06_cardSeverityOnRolledUpValue` |
| **Integration (Testcontainers PostgreSQL)** | `US09_cardsAcrossSitesAndMonths`, `US10_trendHasOnePointPerMonthWithData`, `US10_bySiteOneBarPerSite`, `US11_missingListsAssignedActiveSitesWithoutUpload`, `BR13_inactiveAndUnassignedSitesNeverMissing`, `BR05_viewerSeesOnlyAssignedSitesInEveryPart`, `BR05_unassignedSiteFilterIs403`, `US14_alertsNewestFirstCappedAt200`, `US10_periodRulesFromToFutureTooLong` |
| **Performance** | `NFR01_dashboardOnSeededDataUnder200msServerSide` (seeded demo data, warm) + `EXPLAIN ANALYZE` of the 4 queries saved in the PR |
| **Security** | Role matrix rows for `GET /dashboard` |
| **Frontend (Vitest)** | filters read from and written to the URL; defaults = 12 months to last complete month; card shows "No data"; severity badge has text, not only colour; chart options built for RTL keep the time axis left to right; numbers formatted with Latin digits in Arabic |
| **E2E** | Phase 6 (H2): valid upload → dashboard shows the new KPI values |
| **Manual (DoD)** | Dashboard on demo data in Arabic and English, desktop and tablet width; Lighthouse check later (H4) |

## 9. Learning goals (easy mode)
- **Tech I'll learn:** why an average of averages is wrong and how to store parts that roll up; SQL `group by` over a
  precomputed table; `EXPLAIN ANALYZE`; time zones and "complete month"; ECharts options and tree-shaking; keeping
  filters in the URL; generating realistic demo data with a fixed random seed.
- **The part I'll write myself:** optional in P1. Good candidate: `KpiRollup.combine` and its tests.

## 10. Decisions (approved in advance as recommended, 2026-12-18; change any by telling me)

| ID | Question | Decision (one-line reason) | Alternative not taken |
|---|---|---|---|
| **D-1** | Cards and charts combine monthly values; an average of averages is wrong. | **Store roll-up parts in `kpi_value` (`part_a`, `part_b`: sum/count, outside/valued) and combine them exactly:** a small change to F4's V7 now instead of wrong numbers later. | Average the monthly values (simple, but wrong when row counts differ) |
| **D-2** | How is the 936,000-row demo seed made? | **A Java `DemoSeeder` that feeds generated rows through the real upload use case (no file parse), only if the DB is empty and never in `prod`:** KPIs and severities come from the real code, so the demo can't disagree with real uploads. | SQL `generate_series` + KPIs computed in SQL (faster, but a second KPI implementation) |
| **D-3** | Longest period allowed? | **36 months:** the demo has 24; it bounds the response and the charts. | No limit |
| **D-4** | How many alerts in one response? | **200 newest plus `totalAlerts`:** a panel, not a report; the PDF has the full outlier table. | All alerts |
| **D-5** | Charts with many KPIs? | **One KPI at a time with a picker (cards show all):** different units on one chart can't share an axis. | One chart per KPI (long page) |
| **D-6** | Spike S3B open point: Arabic time axis right-to-left? | **Keep time left to right in both languages (dashboard and PDF):** the same picture in AR and EN, and it matches how numbers and dates are written (LTR). | Invert the axis in Arabic |
| **D-7** | Arabic-Indic or Latin digits in Arabic? | **Latin digits everywhere:** matches the uploaded files and the PDF, avoids mixed digit styles. | Arabic-Indic digits in the Arabic UI |

No ADR needed: D-1 changes a column list in the data model (updated in F4.3a's PR), not an architecture choice.
