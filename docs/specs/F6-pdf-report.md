# Spec F6 — PDF report

- **Release:** 1.0     **Status:** Approved (2026-12-18; decisions approved in advance as recommended)
- **Traces to:** G-1, G-3, G-4 · US-12, US-17 (logo) · BR-05, BR-06, BR-07, BR-13 · NFR-03 · S-07 · ADR-005, ADR-006
- **Sources:** business doc v0.2 §5 F6, ADR-005 + spike S3B rules, `api/openapi.yaml` (reports), threat model (DoS:
  many PDF requests; HTML/script in values), backlog F6.1–F6.2
- **Depends on:** F5.1 (`DashboardService`, roll-ups, missing), F7.1 (thresholds), F2.2 (company names, logo, time zone)

## 1. Goal
A viewer gets a clean A4 PDF for a template, period and sites, in Arabic or English, with the company logo, the KPI
summary, charts, the outlier table and the missing uploads, with exactly the same numbers as the dashboard.

## 2. User stories & acceptance criteria

### Stories (from the business doc)
- **US-12** As a viewer, I generate a PDF report for a dataset + period (+ optional sites) in Arabic or English, with
  the company logo, KPI summary, charts and a table of outliers (site + month + KPI whose severity is `warning` or
  `critical`, BR-06). Generated on demand, not stored in 1.0.

The business doc has no Gherkin for F6; everything below is added in this spec.

### Gherkin
```gherkin
Feature: Generate a PDF (US-12)

  Scenario: Arabic report
    Given the company is "أكمي للمرافق" with a PNG logo
    When nour asks for Climate, 2025-11 → 2026-10, all her sites, lang=ar
    Then she gets 200 application/pdf named "report-climate-2025-11-2026-10-ar.pdf"
    And page 1 is right-to-left with the logo, the Arabic company name, the template name, the period and her sites
    And Arabic text is shaped, and every number + unit reads left to right (spike rule 1)

  Scenario: Same numbers as the dashboard
    When the dashboard and the PDF are asked for the same template, period and sites
    Then every KPI value and severity in the PDF equals the dashboard's

  Scenario: Outlier table
    Then the PDF lists every site-month-KPI with WARNING or CRITICAL in the period, critical first, then newest month

  Scenario: English report without a logo
    Given no logo was uploaded
    When she asks for lang=en
    Then the header shows the English company name only

  Scenario: Site access (BR-05)
    When nour asks for siteIds = [WH-05], which isn't hers
    Then 403 "SITE_NOT_ASSIGNED"

  Scenario: One report at a time per user (threat model: DoS)
    Given nour's report is still being generated
    When she asks for another one
    Then 429 "REPORT_IN_PROGRESS" with a Retry-After header

  Scenario Outline: Who may generate reports
    When <who> calls POST /api/reports
    Then the answer is <status>
    Examples:
      | who       | status |
      | anonymous | 401    |
      | VIEWER    | 200    |
      | UPLOADER  | 200    |
      | ADMIN     | 200    |
```

### Other edge cases covered
| Case | Behaviour |
|---|---|
| Period / template / sites validation | Same rules and codes as the dashboard (F5): `from` ≤ `to`, ≤ 36 months, no future, template exists |
| No data in the period | PDF still generated: header, "No data for this period", missing-uploads section |
| More than 1,000 outliers | The first 1,000 (critical first, newest first) and a line "1,000 of 2,340 shown" (D-4) |
| Values with HTML or script (`<script>`, `=HYPERLINK(...)`) in names | Shown as text: Thymeleaf `th:text` only, never `th:utext` (threat model) |
| Arabic site names with numbers / codes (`مستودع WH-03`) | Codes and numbers wrapped in `dir="ltr"` |
| Long site lists | "All sites (13)" when every visible site is chosen; otherwise the names, wrapped |
| More than 2 reports being generated in the whole app | 429 `REPORT_IN_PROGRESS` with `Retry-After: 5` (D-2) |
| Very long reports | A4 pages with a header (company, template, period) and a footer "Page x of y" on every page |
| Logo bigger than the header box | Scaled down by CSS (max 40 mm × 20 mm), aspect kept |
| `lang` missing | 400 (required by the contract) |
| Fonts | Noto Naskh Arabic + Noto Sans bundled in the jar (OFL licence file included); never OS fonts (spike rule 3) |
| Running in Docker without a display | `java.awt.headless=true` for JFreeChart |
| Stored reports / "past reports" list | Not in 1.0 (business doc MVP cut) |

## 3. Business rules

| Rule | Where it is enforced |
|---|---|
| **BR-05** | `reporting.application.ReportService` calls `analytics.application.DashboardService` with the same site rules (F5), so a PDF can never show more than the dashboard. |
| **BR-06** outliers | The outlier list comes from `kpi_value` rows with severity ≠ OK in the period and sites (via `analytics`), ordered critical first, then month desc, then site code. |
| **BR-07** | "Generated on …" shows the company time zone; months come from `YearMonth`. |
| **BR-13** | The "Missing uploads" section uses F5's `missing` result. |
| Same numbers as the dashboard (D-1) | One source: `DashboardService` + `KpiRollup`; the PDF does no maths of its own. Number format shared rule: Latin digits, at most 2 decimals, trailing zeros dropped, thousands separator; same rule as the dashboard UI. |
| Spike S3B rules (ADR-005) | 1. `<span dir="ltr">` around number + unit, codes, dates and months inside Arabic text (a Thymeleaf fragment `ltr(value)` so it's never forgotten). 2. `SvgSizeFixer` post-processes JFreeSVG output (integer `width`/`height` + `viewBox`). 3. Bundled fonts registered with the renderer by file. |
| Charts | JFreeChart → SVG via JFreeSVG, embedded inline: one trend line chart per KPI (time left to right in both languages, F5 D-6) and one site-comparison bar chart per KPI, two charts per row; threshold lines drawn when set. Arabic labels shaped (proven in the spike). |
| Escaping (threat model) | `th:text` only; a test renders a site named `<b>x</b>` and checks the literal text appears. |
| DoS (threat model) | `ReportThrottle`: one report at a time per user, at most 2 in the whole app (in-memory, D-2). Log line per report: user id, template id, period, pages, size, milliseconds; never contents. |
| Memory | Rendering is one report at a time per user and at most 2 overall; the `memoryTest` task (F4.2) also renders the biggest demo report with `-Xmx384m` and checks the time (D-5). |

## 4. UX

### S-07 Reports (`/reports`, every signed-in role)
- Form: template, period (from → to), sites (multi-select; empty = all visible), language (default: UI language),
  "Generate PDF". Opened from the dashboard's "Export PDF", it's pre-filled with the dashboard filters.
- Generate: button disabled + spinner "Preparing your report…"; the PDF downloads when ready (fetch with the CSRF
  header → blob → download). 429 shows "A report is already being prepared. Try again in a few seconds."
- States: idle · generating · done (toast) · error banner from the `code`.
- PrimeVue: `Select`, `DatePicker` (month), `MultiSelect`, `SelectButton` (language), `Button`, `Message`.

### PDF layout (A4 portrait)
1. **Header (page 1):** logo, company name (report language), "Climate report", period, sites, generated on/by.
2. **KPI summary:** table of KPI, value + unit, severity (word + symbol, readable in black and white).
3. **Charts:** per KPI, trend and site comparison side by side.
4. **Outliers:** site, month, KPI, value, threshold, severity.
5. **Missing uploads:** month + site names, or "All sites uploaded".
- Every page: running header (company · template · period) and footer "Page x of y".
- Arabic: `<html dir="rtl" lang="ar">`, tables read right to left, numbers stay LTR.

### Copy (en / ar) (frontend keys; the PDF template uses a server-side `messages_{en,ar}.properties`)
| Key | English | العربية |
|---|---|---|
| `reports.title` | Reports | التقارير |
| `reports.generate` | Generate PDF | إنشاء ملف PDF |
| `reports.language` | Report language | لغة التقرير |
| `reports.preparing` | Preparing your report… | جارٍ تجهيز التقرير… |
| `errors.REPORT_IN_PROGRESS` | A report is already being prepared. Try again in a few seconds. | يتم تجهيز تقرير بالفعل. حاول مرة أخرى بعد ثوانٍ. |
| `pdf.summary` | KPI summary | ملخص المؤشرات |
| `pdf.outliers` | Outliers | القيم الخارجة عن الحدود |
| `pdf.missing` | Missing uploads | الملفات الناقصة |
| `pdf.generatedOn` | Generated on {date} by {name} | أُنشئ في {date} بواسطة {name} |
| `pdf.page` | Page {x} of {y} | صفحة {x} من {y} |
| `pdf.noData` | No data for this period | لا توجد بيانات لهذه الفترة |

## 5. API changes (update `api/openapi.yaml` first, then `pnpm -C frontend gen:api`)

| Change | Why |
|---|---|
| `POST /reports`: add `401`, `404` (template), `429` (`REPORT_IN_PROGRESS` + `Retry-After`); `403` = `SITE_NOT_ASSIGNED`; `400` codes as the dashboard | §2 |
| `200`: document `Content-Disposition: attachment; filename="report-<slug>-<from>-<to>-<lang>.pdf"` | Download name |
| `api-conventions.md`: `REPORT_IN_PROGRESS` (429) | New code |

Role matrix: `POST /reports` → anonymous 401; VIEWER / UPLOADER: visible sites; ADMIN: all.

## 6. Data changes
None (not stored in 1.0). New resources: `backend/src/main/resources/reports/report.html` (Thymeleaf),
`reports/report.css`, `reports/messages_en.properties`, `reports/messages_ar.properties`,
`fonts/NotoNaskhArabic-*.ttf`, `fonts/NotoSans-*.ttf`, `fonts/OFL.txt`.

### Dependencies (all named in ADR-005; versions pinned in `libs.versions.toml`, checked with context7 at plan time)
`io.github.openhtmltopdf:openhtmltopdf-pdfbox`, `-rtl-support` (ICU4J), `-svg-support` (Batik), `org.jfree:jfreechart`,
`org.jfree:org.jfree.svg`, `org.thymeleaf:thymeleaf` (the engine only, D-3).

## 7. Tasks (each ≤ 1 PR, < 400 lines; backlog IDs)

- [ ] **F6.1a** (split of F6.1, D-6) Report skeleton: dependencies, bundled fonts, standalone Thymeleaf engine,
  `report.html` (header, KPI summary, outliers, missing), `ltr` fragment, `ReportService` on `DashboardService`,
  `ReportThrottle`, `POST /api/reports`, contract update. Tests: PDF text (PDFBox) has the Arabic company name and the
  same numbers as the dashboard; escaping; throttle; role matrix.
- [ ] **F6.1b** Charts: JFreeChart trend + comparison as SVG, `SvgSizeFixer`, threshold lines, Arabic labels;
  memory/time check in `memoryTest`. Test: SVG has integer size + `viewBox`; page 1 rendered to PNG as a CI artifact
  for a visual check.
- [ ] **F6.2** Frontend S-07: form, pre-fill from the dashboard, download, 429 message, AR/EN. Vitest.

Order: F6.1a → F6.1b → F6.2 (F6.2 can start after F6.1a).

## 8. Test plan

| Level | Tests (names carry IDs) |
|---|---|
| **Unit** | `NFR03_ltrFragmentWrapsNumbersUnitsCodesDates`, `NFR03_svgSizeFixerWritesIntegersAndViewBox`, `US12_numberFormatSameAsDashboard`, `US12_outliersOrderedCriticalThenNewest`, `US12_reportThrottleOnePerUserTwoOverall` |
| **Integration (Testcontainers PostgreSQL)** | `US12_arabicPdfHasCompanyNameAndRtl` (PDFBox text + `dir` in the HTML), `US12_pdfNumbersEqualDashboard`, `US12_noLogoShowsNameOnly`, `US12_outliersCappedAt1000`, `US12_htmlInSiteNameIsEscaped`, `BR05_reportForUnassignedSiteIs403`, `US12_secondReportWhileRunningIs429` |
| **Memory / speed** | `NFR03_fullDemoReportUnder384mHeap` (in `memoryTest`, prints pages, size and time) |
| **Security** | Role matrix row for `POST /reports`; CSRF on it |
| **Frontend (Vitest)** | pre-fill from dashboard query; button disabled while generating; 429 message; download name from `Content-Disposition` |
| **Manual (DoD)** | Open the Arabic and English PDFs from demo data and check shaping, RTL tables, charts, logo, page numbers |

## 9. Learning goals (easy mode)
- **Tech I'll learn:** HTML-to-PDF with print CSS (`@page`, running headers, page counters), Arabic shaping and bidi
  in practice, server-side charts as SVG, embedding fonts and their licences, throttling expensive endpoints,
  downloading a binary response with fetch.
- **The part I'll write myself:** optional in P1. Good candidate: the `ltr` Thymeleaf fragment and its test.

## 10. Decisions (approved in advance as recommended, 2026-12-18; change any by telling me)

| ID | Question | Decision (one-line reason) | Alternative not taken |
|---|---|---|---|
| **D-1** | Where do the PDF's numbers come from? | **From `DashboardService` only; the PDF does no maths:** the PDF and the dashboard can never disagree. | Separate report queries (could drift) |
| **D-2** | How to stop many PDF requests from taking the server down? | **In-memory throttle: one per user, two in the whole app, 429 `REPORT_IN_PROGRESS` + `Retry-After`:** simple, fits one container. | A job queue with polling (more parts; needed only with many users) |
| **D-3** | Thymeleaf with Spring MVC view resolution or the engine alone? | **The engine alone (`org.thymeleaf:thymeleaf` + our own `TemplateEngine` bean):** keeps MVC views and the SPA fallback (T0.3) untouched. | `spring-boot-starter-thymeleaf` (adds a view resolver we don't want) |
| **D-4** | Very long outlier tables? | **First 1,000 rows (critical first, newest first) + a "shown of total" line:** keeps the PDF readable and the render bounded. | Every outlier (could be thousands of pages) |
| **D-5** | ADR-005 says "measure Batik's memory in F6". How? | **Reuse F4's `memoryTest` task with `-Xmx384m`: render the biggest demo report and record pages, size and time:** one place for memory budgets. If it fails, that result becomes an ADR. | Measure once by hand |
| **D-6** | F6.1 (8 h, template + fonts + data + charts + throttle) is > 400 lines. | **Split into F6.1a (report without charts) and F6.1b (charts + memory check), same 8 h.** | One PR |

No new ADR: every library and rule here is already in ADR-005 and the spike; D-5 may produce one if the budget fails.
