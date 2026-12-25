# P1 — ReportHub · Architecture (with the reason for every choice)

> Status: **v0.2, reviewed in Session 2 (2026-12-05)**: ADR-001…007 written in `docs/adr/`, C4 diagrams added (§1.1),
> threat model in `docs/threat-model.md`. Versions: use the latest GA at setup time and pin them in `CLAUDE.md`.

---

## 1. Architecture at a glance

**Style:** a **modular monolith**, one Spring Boot app that also serves the built Vue SPA, plus PostgreSQL.

```mermaid
flowchart LR
  U[Browser: Vue 3 SPA] -- HTTPS JSON + session cookie --> A[Spring Boot app]
  A -- JDBC --> D[(PostgreSQL)]
  A -- SMTP/API (1.1) --> M[Email provider]
  A -- serves static files --> U
```

**Why a modular monolith (not microservices):** one developer, one small team per client, one deployable, and
free hosting with a single container. Modules with clear boundaries give 90 % of the design benefit with
10 % of the operational cost. You'll be able to explain exactly this trade-off to clients.

**Why the SPA is served by Spring Boot (same origin):** no CORS, session cookies just work, and one container on
free hosting. The trade-off is that frontend and backend deploy together, which is fine at this size (ADR-002).

### 1.1 C4 diagrams

**Level 1 — System context** (who uses ReportHub and what it talks to):

```mermaid
flowchart TB
  admin["👤 Admin<br/>sets up sites, users, templates, thresholds"]
  uploader["👤 Site uploader<br/>uploads the monthly Excel/CSV"]
  viewer["👤 Manager / viewer<br/>reads dashboard, downloads PDF"]
  rh["<b>ReportHub</b><br/>validates files, calculates KPIs,<br/>dashboard, alerts, PDF reports"]
  mail["📧 Email provider (1.1)<br/>scheduled reports"]
  admin --> rh
  uploader --> rh
  viewer --> rh
  rh -. "SMTP (1.1)" .-> mail
```

**Level 2 — Containers** (what runs, and how the pieces connect):

```mermaid
flowchart LR
  subgraph browser["User's browser"]
    spa["Vue 3 SPA<br/>TypeScript, Pinia, ECharts, vue-i18n"]
  end
  subgraph host["One Docker container — ADR-002, ADR-007, ADR-010"]
    app["Spring Boot app (Java 25)<br/>modules: identity, sites, datasets, ingestion,<br/>analytics, reporting, audit, demo, shared<br/>also serves the built SPA"]
  end
  db[("PostgreSQL 17 (Docker)<br/>data, KPIs, alerts, audit,<br/>sessions (Spring Session JDBC)")]
  mail["Email provider (1.1)"]
  spa -- "HTTPS JSON + session cookie + CSRF token" --> app
  app -- "serves index.html, JS, CSS" --> spa
  app -- "JDBC (Flyway, JPA, JdbcClient)" --> db
  app -. "SMTP (1.1)" .-> mail
```

## 2. Technology choices

| Layer | Technology (hint) | Why this one | What you'll learn |
|---|---|---|---|
| Language | **Java 25 (LTS)** | Your strongest language; records, pattern matching and virtual threads | Modern Java features in a real app |
| Backend framework | **Spring Boot 4.x** | Industry standard for business backends; what clients ask for | Boot 4 config, validation, problem details |
| Build | **Gradle (Kotlin DSL)** | Same as your daily work; fast incremental builds | Multi-module build, version catalog (`libs.versions.toml`) |
| Persistence | **Spring Data JPA + Hibernate**, plus **JdbcClient** for batch inserts and KPI queries | JPA for CRUD; plain SQL where performance matters (bulk rows, aggregates) | When to drop to SQL; batch inserts |
| Database | **PostgreSQL 17** | Free, robust, great aggregates/window functions, free hosted tiers (Neon) | `GROUP BY`, `date_trunc`, window functions, indexes |
| Migrations | **Flyway** | Versioned schema, reproducible environments | Forward-only migrations, seed data |
| Excel/CSV | **Apache POI (streaming `XSSF` event / `SXSSF`)** + **Apache Commons CSV** | Most mature Java Excel library; streaming avoids loading 10 MB into memory | Streaming parsing, validation pipeline |
| PDF | **Thymeleaf HTML template → OpenHTMLtoPDF (maintained fork) + RTL support**; charts as SVG via **JFreeChart + JFreeSVG** | Templates are HTML/CSS (easy to style, bilingual); Arabic shaping via ICU4J | HTML-to-PDF, Arabic shaping, server-side charts (**spike in Session 3**) |
| Security | **Spring Security**, session-based login (HttpOnly, SameSite=Lax cookie), CSRF token, BCrypt; sessions stored in Postgres via **Spring Session JDBC** so they survive free-tier sleep and deploys (ADR-003) | Same-origin SPA → sessions are the simplest secure option; JWT comes in P3 | Security filter chain, method security `@PreAuthorize` |
| API docs/contract | **OpenAPI 3.1** (`api/openapi.yaml`) + **springdoc** UI; TS client via **openapi-typescript** | Contract-first: frontend and backend agree before coding | Contract-first workflow |
| Frontend | **Vue 3 + Vite + TypeScript**, Composition API, **Pinia**, **Vue Router** | Vue is your strongest frontend → you can focus on learning the SDLC loop | `<script setup>`, composables, Pinia stores |
| UI kit | **PrimeVue 4.5** (MIT, pinned: ADR-008; DataTable, FileUpload, DatePicker) + **Tailwind CSS 4** + `tailwindcss-primeui` | Rich data tables and forms out of the box, RTL-capable | Theming, RTL layout |
| Charts | **Apache ECharts** (`vue-echarts`) | Excellent time-series and bar charts, RTL support, free | Chart options, responsive charts |
| i18n | **vue-i18n** (AR/EN), `dir="rtl"` switching | Arabic-first market | ICU messages, RTL CSS logical properties |
| Testing | **JUnit 5, AssertJ, Mockito, Testcontainers (PostgreSQL)**, **Vitest + Vue Test Utils**, **Playwright** (2 smoke flows) | Real DB in tests; fast frontend unit tests; one end-to-end proof | TDD with Claude, Testcontainers |
| Quality | **Spotless** (formatting), **Checkstyle** or **ErrorProne**, ESLint + Prettier | Consistent code that Claude also follows | Automated style gates |
| Local env | **Docker Compose** (Postgres, Mailpit) | One command to run dependencies | Compose basics |
| CI/CD | **GitHub Actions** | Free for public repos | Build, test, Docker image, deploy |
| Hosting | **One Docker container** + PostgreSQL with Docker Compose on one PC, published by **Tailscale Funnel**: production (ADR-010) and, separately, the public demo (ADR-011) | Free, simple, single deployable | Deploying a container, env vars, health checks |

**Alternatives considered (put them in ADRs):** React instead of Vue (saved for P2–P4); JWT instead of
sessions (P3); JasperReports instead of HTML→PDF (heavier designer, harder Arabic); Chart.js instead of
ECharts (simpler but weaker time-series).

## 3. Module structure (backend)

```
backend/src/main/java/dev/hossam/reporthub/
  identity/     users, roles, site access, login            (F1)
  sites/        sites CRUD                                   (F2)
  datasets/     templates, columns, KPI definitions          (F3)
  ingestion/    upload, parse, validate, store, history      (F4)
  analytics/    KPI calculation, dashboard queries, alerts   (F5, F7)
  reporting/    PDF generation, scheduled reports (1.1)      (F6, F8)
  audit/        audit log                                    (BR-09)
  demo/         demo seed + demo mode; local/demo profiles only, never prod (F5.2, H3, ADR-009)
  shared/       errors (problem+json), time, security utils, config
```

**Each module:** `api` (controllers, DTOs) → `application` (use cases, transactions) → `domain` (entities, pure
rules like validation and threshold severity) ← `infra` (repositories, POI parser, PDF renderer).
**Rule:** modules talk via `application` services or events, never via each other's repositories. Verify it with
**Spring Modulith**'s `ApplicationModules.verify()` test. Learning bonus: Modulith documents modules automatically.

## 4. Data model (sketch; final version in `docs/data-model.md`, Session 3)

> Session 3 changes: no separate `alert` table (alerts = `kpi_value` with severity ≠ OK), `kpi_threshold` 1:1 per KPI,
> `template_site` for BR-13, `company_settings`, Spring Session tables. See `docs/data-model.md`.

```mermaid
erDiagram
  APP_USER ||--o{ USER_SITE : "access"
  SITE ||--o{ USER_SITE : ""
  DATASET_TEMPLATE ||--o{ TEMPLATE_COLUMN : has
  DATASET_TEMPLATE ||--o{ KPI_DEFINITION : has
  KPI_DEFINITION ||--o{ THRESHOLD : has
  UPLOAD }o--|| SITE : for
  UPLOAD }o--|| DATASET_TEMPLATE : of
  UPLOAD ||--o{ DATA_ROW : contains
  UPLOAD ||--o{ KPI_VALUE : produces
  KPI_VALUE ||--o{ ALERT : may_raise
```

- `upload(id, site_id, template_id, period_month date, version, status active|superseded, file_name, row_count, uploaded_by, uploaded_at)`
  with a **partial unique index** on `(site_id, template_id, period_month) WHERE status='active'` → enforces **BR-01**.
- `data_row(upload_id, row_no, values jsonb)` keeps the schema generic across templates. Index the KPI queries;
  measure with `EXPLAIN ANALYZE` (a learning moment: JSONB vs typed columns, record the decision in an ADR).
- `kpi_value(upload_id, kpi_id, value numeric, severity)` is precomputed on upload → fast dashboard (**NFR-01**, **BR-04**).

## 5. API outline (contract in `api/openapi.yaml`)

```
POST /api/auth/login | POST /api/auth/logout | GET /api/me
GET/POST/PUT /api/sites            GET/POST/PUT /api/templates     GET /api/templates/{id}/excel-template
POST /api/uploads (multipart)      → 201 | 422 problem+json with errors[]{row,column,code,message}
GET  /api/uploads?site&template&month   GET /api/uploads/{id}/history
GET  /api/dashboard?template&from&to&sites  → kpis[], trend[], bySite[], alerts[], missing[]
POST /api/reports (template, from, to, sites, lang) → application/pdf
GET/PUT /api/thresholds            GET/POST/PUT /api/users
```

Errors: RFC 9457 `application/problem+json` with stable `code` (e.g., `UPLOAD_VALIDATION_FAILED`,
`SITE_NOT_ASSIGNED`).

## 6. Key flow: upload & validate (F4)

```mermaid
sequenceDiagram
  participant UI as Vue Upload page
  participant API as ingestion API
  participant P as Parser (POI streaming)
  participant V as Validator (domain)
  participant DB as PostgreSQL
  UI->>API: POST /api/uploads (file, site, template, month)
  API->>API: check role + site access (BR-05), size/rows (BR-02)
  API->>P: stream rows
  P->>V: header check (BR-03), row-by-row validation
  V-->>API: errors[] or valid rows
  alt any error
    API-->>UI: 422 with all errors, nothing saved
  else valid
    API->>DB: tx: supersede old active, insert upload + rows (batch), compute KPIs, alerts, audit
    API-->>UI: 201 upload summary + alerts
  end
```

## 7. Cross-cutting

- **Validation:** Bean Validation for DTOs; domain validators for file rows (pure functions → easy TDD).
- **Time:** `java.time`, period stored as the first day of the month (`date`); company timezone in settings (BR-07).
- **Logging:** structured JSON logs, request ID; never log file contents or passwords.
- **Config:** `application.yml` + env vars; profiles `local`, `test`, `prod`, `demo`.
- **Demo mode:** a nightly job resets data from the seed (NFR-06); banner "Demo, data resets nightly".

## 8. Testing strategy

| Level | What | Tools |
|---|---|---|
| Unit (most) | Validators, KPI calculation, severity rules (test names include BR IDs) | JUnit 5, AssertJ |
| Integration | Repositories, upload endpoint with real files in `src/test/resources`, KPI SQL | Spring Boot Test + Testcontainers |
| Architecture | Module boundaries | Spring Modulith verify |
| Frontend | Stores, components (upload errors list, KPI card) | Vitest |
| E2E | Login → upload → see dashboard → download PDF | Playwright |

## 9. Repository layout

```
p1-report-hub/
  backend/  (Gradle, Spring Boot)      frontend/ (Vite, Vue)        api/openapi.yaml
  infra/docker-compose.yml             Dockerfile (multi-stage: build frontend → copy into Boot jar → JRE image)
  docs/ (01-business, 02-architecture, adr/, specs/, backlog.md, session-log.md)
  .github/workflows/ci.yml             CLAUDE.md   README.md
```

## 10. ADRs to write in Session 2

ADR-001 Modular monolith + Spring Modulith · ADR-002 SPA served by Spring Boot (same origin) · ADR-003 Session
auth over JWT · ADR-004 Generic rows in JSONB vs typed tables · ADR-005 HTML→PDF with OpenHTMLtoPDF ·
ADR-006 ECharts · ADR-007 Hosting: one container + Neon (superseded) · ADR-010 One PC + Tailscale Funnel · ADR-011 Public demo beside production.

## 11. Spikes and risks

| Risk | Spike (time-box) |
|---|---|
| Arabic shaping and charts in PDF | Session 3: 1-hour spike rendering an Arabic HTML table + SVG chart to PDF |
| Memory on free hosting with POI | Use streaming parser; test a 10 MB file with `-Xmx384m` |
| Free tier sleeps → slow first load | Health-check pinger + "waking up" screen; document it in the README |

## 12. Learning map for P1 (what each session adds)

Session 0: Gradle Kotlin DSL, Vite, Docker Compose · Session 3: Flyway, JSONB, OpenAPI · F1: Spring Security sessions +
CSRF with an SPA · F3–F4: POI streaming, validation pipeline, multipart upload · F5: SQL aggregates, ECharts,
Pinia · F6: Thymeleaf → PDF, Arabic shaping · Deploy: multi-stage Docker, GitHub Actions, Docker Compose + Tailscale Funnel (ADR-010).
