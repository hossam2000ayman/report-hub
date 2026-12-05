# P1 — ReportHub · Business Requirements (walkthrough)

> Status: **Draft v0.1, to challenge in Session 1.** Working name; rename freely.
> IDs: `G` goal · `F` feature · `US` user story · `BR` business rule · `NFR` non-functional · `S` screen · `Q` open question.

---

## 1. The story in one paragraph

Many small and mid-size companies run on Excel. Every month someone collects spreadsheets from branches or sites,
copies numbers into a "master" file, builds charts by hand and emails a PDF to management. It's slow, error-prone
and nobody trusts the numbers. **ReportHub** lets each site upload its monthly Excel/CSV file, validates it against
a template, stores the data, calculates the KPIs automatically, shows a live dashboard and produces a clean
Arabic/English PDF report that can be downloaded or emailed on schedule.

**Demo scenario (seeded data):** a facilities company monitors **temperature and humidity across 13 warehouse
sites** (the same shape as a real Mostaql request from Nov 2026), plus a second dataset, **monthly branch
sales**, to show the system is generic.

## 2. Who it's for

| Persona | Who | Wants | Pain today |
|---|---|---|---|
| **Admin** (company owner / IT) | 1 per company | Set up sites, users, templates, KPI thresholds | Rebuilding the Excel master every month |
| **Site uploader** | Site/branch supervisor | Upload this month's file and see if it's accepted | Emailing files back and forth, format mistakes |
| **Manager / viewer** | Operations manager, executive | See KPIs, trends, outliers; get the PDF | Waiting days for a report; not trusting numbers |

## 3. Goals, non-goals

**Goals**
- G-1: Cut monthly reporting from days to minutes (upload → dashboard → PDF).
- G-2: Catch bad data at upload with clear row/column error messages.
- G-3: Give management one trusted dashboard with trends and threshold alerts.
- G-4 (portfolio): show clean Spring Boot + Vue engineering, Excel/PDF handling and a real deployed demo.

**Non-goals (Release 1.0)**
- Not a general BI tool (no drag-and-drop chart builder).
- No live sensor/IoT integration (files only).
- No multi-company SaaS signup (one company per deployment; multi-tenancy is P3's job).

**Anti-goals (would make it a failure even if it "works")**
- Silently accepting malformed files or guessing values.
- A dashboard that's slow (> 2 s) or wrong after a re-upload.

## 4. Scope by release

| Release | Includes |
|---|---|
| **1.0 MVP** | F1 auth & users · F2 sites · F3 dataset templates · F4 upload & validation · F5 dashboard · F6 PDF report · F7 thresholds & alerts (in-app) |
| 1.1 | F8 scheduled email reports · F9 comparisons (month vs month, site vs site) · CSV export |
| 2.0 (ideas) | Google Sheets import, API ingestion, more chart types |

## 5. Features & user stories

### F1 — Sign in & users
- **US-01** As an admin, I invite a user by email and assign a role (Admin, Uploader, Viewer) and the sites they can access.
- **US-02** As a user, I sign in with email + password and stay signed in for the working day.
```gherkin
Scenario: Uploader only sees assigned sites
  Given user "sara" is an Uploader assigned to site "Warehouse 03"
  When she opens the upload page
  Then she can only choose "Warehouse 03"
```

### F2 — Sites
- **US-03** As an admin, I create/edit/deactivate sites (name AR/EN, code, city).

### F3 — Dataset templates
- **US-04** As an admin, I define a dataset template: name, columns (name, type: number/date/text, required, unit, min/max), and the KPIs to compute (avg/min/max/sum/count over a column, % of rows outside a threshold).
- **US-05** As an uploader, I download an empty Excel template for a dataset so my file always has the right columns.

### F4 — Upload & validation
- **US-06** As an uploader, I upload an `.xlsx` or `.csv` file for one site, one dataset and one month.
- **US-07** As an uploader, if the file has errors, I see a list of every error with row, column and reason, and nothing is saved.
- **US-08** As an uploader, I can replace an upload for the same site/dataset/month; the dashboard updates and the old version is kept in history.
```gherkin
Scenario: Reject file with invalid values
  Given the "Climate" template requires column "Temperature (°C)" as a number between -30 and 70
  When I upload a file where row 15 has "abc" in "Temperature (°C)"
  Then the upload is rejected
  And I see "Row 15, Temperature (°C): must be a number"
  And no data from the file is saved

Scenario: Re-upload replaces the month
  Given "Warehouse 03 / Climate / 2026-10" was uploaded before
  When I upload a corrected file for the same site, dataset and month
  Then the dashboard shows the new values
  And the upload history shows both versions with uploader and time
```

### F5 — Dashboard
- **US-09** As a viewer, I see KPI cards (e.g., avg temperature, % readings above threshold) for a chosen dataset, period and site(s).
- **US-10** As a viewer, I see a trend chart per month and a site comparison chart; I can filter by site, period and dataset.
- **US-11** As a viewer, I see which sites haven't uploaded this month ("missing uploads").

### F6 — PDF report
- **US-12** As a viewer, I generate a PDF report for a dataset + period (+ optional sites) in Arabic or English, with the company logo, KPI summary, charts and a table of outliers.

### F7 — Thresholds & alerts
- **US-13** As an admin, I set thresholds per KPI (e.g., temperature > 30 °C = warning, > 35 = critical).
- **US-14** As a viewer, I see alert badges on the dashboard and in a list after each upload that breaks a threshold.

### F8 — Scheduled reports (1.1)
- **US-15** As an admin, I schedule a monthly PDF report emailed to a list of recipients on day N.

## 6. Business rules

| ID | Rule |
|---|---|
| BR-01 | One **active** upload per (site, dataset, month). A new upload replaces it; old versions stay in history, read-only. |
| BR-02 | A file is accepted only if **all** rows pass validation (all-or-nothing). Max 10 MB, max 50,000 rows. |
| BR-03 | Column headers must match the template (case- and space-insensitive; Arabic or English header accepted). |
| BR-04 | KPIs are recalculated from stored rows after every accepted upload. Never cache stale values after a replace. |
| BR-05 | Uploaders can upload only for their assigned sites; viewers see only assigned sites; admins see all. |
| BR-06 | Threshold severity: `ok` < warning ≤ `warning` < critical ≤ `critical`. An alert is created per (site, KPI, month) breach. |
| BR-07 | Months are calendar months in the company's timezone (default Africa/Cairo). |
| BR-08 | Deactivated sites keep their history but can't receive uploads. |
| BR-09 | Every upload, replace, template change and user change is recorded in an audit log (who, what, when). |

## 7. Screens

| ID | Screen | Main elements |
|---|---|---|
| S-01 | Sign in | email, password, language switch |
| S-02 | Dashboard | dataset/period/site filters, KPI cards, trend chart, site comparison, alerts panel, missing uploads |
| S-03 | Upload | site, dataset, month, drag-drop file, validation result list, history |
| S-04 | Templates | list, editor (columns, KPIs), download empty template |
| S-05 | Sites | list, create/edit |
| S-06 | Users | list, invite, roles, site access |
| S-07 | Reports | generate PDF (language, period, sites), past reports |
| S-08 | Thresholds | per dataset KPI thresholds |

Text sketch of S-02:
```
[ReportHub]  Dataset: Climate ▾  Period: 2026-01 → 2026-10 ▾  Sites: All ▾        [AR|EN]  [Export PDF]
┌ Avg Temp ┐ ┌ Max Temp ┐ ┌ % > 30°C ┐ ┌ Avg Humidity ┐      Alerts (3)        Missing uploads (2)
│ 24.6 °C  │ │ 37.1 °C  │ │  8.4 % ▲ │ │   61 %       │      ● WH-07 critical   WH-11, WH-12
└──────────┘ └──────────┘ └──────────┘ └──────────────┘      ● WH-02 warning
[ Trend: avg temp by month ─────────╱╲──── ]  [ Sites compared: bar chart, 13 sites ]
```

## 8. Non-functional requirements

| ID | Requirement |
|---|---|
| NFR-01 | Dashboard loads in < 2 s for 13 sites × 24 months × ~3,000 rows/month. |
| NFR-02 | Upload validation of a 10 MB file in < 10 s, with progress shown. |
| NFR-03 | Full Arabic (RTL) and English UI; PDF in both languages with correct Arabic shaping. |
| NFR-04 | Passwords hashed (BCrypt/Argon2); HTTPS only; role checks on the server for every endpoint. |
| NFR-05 | Works on desktop and tablet browsers (latest Chrome, Edge, Safari). |
| NFR-06 | Demo instance resets nightly to seed data; demo users can't send real emails. |

## 9. Success metrics (for the portfolio demo)
- A client can log in with the demo account and get a PDF in under 1 minute without help.
- Lighthouse performance ≥ 85 on the dashboard; test coverage ≥ 70 % on backend domain logic.

## 10. Open questions (answer in Session 1)
- Q-1: Should KPIs support formulas across two columns (e.g., heat index from temp + humidity) in 1.0, or 1.1?
- Q-2: One company per deployment is enough for the demo. Confirm.
- Q-3: Which chart library (Apache ECharts vs Chart.js)? See the architecture doc.
- Q-4: Email provider for 1.1 (Resend free tier vs Brevo SMTP)?

## 11. How this helps you sell
Use it in proposals for: "dashboard from Excel", "reports system", "data analysis web app", "monthly
reports for management", "KPIs". Proposal line: *"Here's a live demo of a similar system I built: upload Excel →
validated data → dashboard → Arabic/English PDF: <link>"*.
