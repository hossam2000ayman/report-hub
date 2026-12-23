# Data model — P1 ReportHub

- **Date:** 2026-12-05 (Session 3) · Source: `02-architecture.md` §4 + Session 1 rules (BR-10…BR-14)
- PostgreSQL 17 · Flyway forward-only migrations · ids are `bigint generated always as identity`
- Times are `timestamptz` (UTC); a month is a `date` on the 1st day (BR-07)

## ER diagram

```mermaid
erDiagram
  COMPANY_SETTINGS {
    smallint id PK "always 1"
    text name_en
    text name_ar
    bytea logo
    text logo_content_type
    text timezone "default Africa/Cairo"
  }
  APP_USER {
    bigint id PK
    text email UK "stored lower-case"
    text password_hash "BCrypt"
    text display_name
    text role "ADMIN | UPLOADER | VIEWER"
    boolean active
    boolean must_change_password
    timestamptz created_at
  }
  SITE {
    bigint id PK
    text code UK
    text name_en
    text name_ar
    text city
    boolean active
  }
  USER_SITE {
    bigint user_id PK, FK
    bigint site_id PK, FK
  }
  DATASET_TEMPLATE {
    bigint id PK
    text name_en
    text name_ar
    timestamptz created_at
    timestamptz updated_at
  }
  TEMPLATE_COLUMN {
    bigint id PK
    bigint template_id FK
    int position
    text column_key "stable JSONB key"
    text header_en
    text header_ar
    text type "NUMBER | DATE | TEXT"
    boolean required
    text unit
    numeric min_value
    numeric max_value
  }
  TEMPLATE_SITE {
    bigint template_id PK, FK
    bigint site_id PK, FK
  }
  KPI_DEFINITION {
    bigint id PK
    bigint template_id FK
    text code
    text name_en
    text name_ar
    text aggregation "AVG | MIN | MAX | SUM | COUNT | PCT_OUTSIDE"
    bigint column_id FK
    text row_limit_op "GT | GTE | LT | LTE (PCT_OUTSIDE only)"
    numeric row_limit_value
    text unit
  }
  KPI_THRESHOLD {
    bigint kpi_id PK, FK
    text direction "ABOVE | BELOW"
    numeric warning_value
    numeric critical_value
  }
  UPLOAD {
    bigint id PK
    bigint site_id FK
    bigint template_id FK
    date period_month
    int version
    text status "ACTIVE | SUPERSEDED"
    text file_name
    bigint file_size
    int row_count
    bigint uploaded_by FK
    timestamptz uploaded_at
  }
  DATA_ROW {
    bigint upload_id PK, FK
    int row_no PK
    jsonb row_values
  }
  KPI_VALUE {
    bigint id PK
    bigint upload_id FK
    bigint kpi_id FK
    bigint site_id FK
    date period_month
    numeric value
    text severity "OK | WARNING | CRITICAL"
  }
  AUDIT_LOG {
    bigint id PK
    timestamptz at
    bigint actor_id FK
    text action
    text entity_type
    bigint entity_id
    jsonb details
  }

  APP_USER ||--o{ USER_SITE : "can access"
  SITE ||--o{ USER_SITE : ""
  DATASET_TEMPLATE ||--|{ TEMPLATE_COLUMN : has
  DATASET_TEMPLATE ||--o{ TEMPLATE_SITE : "expected from"
  SITE ||--o{ TEMPLATE_SITE : ""
  DATASET_TEMPLATE ||--o{ KPI_DEFINITION : computes
  TEMPLATE_COLUMN ||--o{ KPI_DEFINITION : "over column"
  KPI_DEFINITION ||--o| KPI_THRESHOLD : "has"
  SITE ||--o{ UPLOAD : for
  DATASET_TEMPLATE ||--o{ UPLOAD : of
  APP_USER ||--o{ UPLOAD : "uploaded by"
  UPLOAD ||--|{ DATA_ROW : contains
  UPLOAD ||--o{ KPI_VALUE : produces
  KPI_DEFINITION ||--o{ KPI_VALUE : ""
  APP_USER ||--o{ AUDIT_LOG : "did"
```

## How the rules live in the database

| Rule | Enforced by |
|---|---|
| BR-01 one active upload per (site, template, month) | `create unique index ux_upload_active on upload (site_id, template_id, period_month) where status = 'ACTIVE'` |
| BR-01 versions kept | `unique (site_id, template_id, period_month, version)`; old rows stay with `status = 'SUPERSEDED'` |
| BR-02 all-or-nothing | One transaction: supersede old → insert upload → batch insert rows → KPIs → audit. Any error rolls back all |
| BR-04 / BR-06 fresh KPIs + alerts | On replace, the old upload's `kpi_value` rows are deleted and the new ones inserted in the same transaction |
| BR-07 month | `check (extract(day from period_month) = 1)` |
| BR-11 columns locked | Application check: "template has any upload" → reject column changes with `TEMPLATE_LOCKED` |
| BR-12 threshold change | Update `kpi_value.severity` for that KPI in one statement |
| BR-13 missing uploads | `template_site` × complete months − active uploads, active sites only |
| BR-14 deactivated users | `app_user.active = false` → login refused; their sessions deleted |
| Email unique, case-insensitive | Stored lower-case + unique constraint |

## Decisions made here (changes from the architecture sketch)

1. **No separate `alert` table.** An alert *is* a `kpi_value` with severity `WARNING` or `CRITICAL`. One fewer
   table, and BR-12 (threshold change) becomes a single `UPDATE` instead of delete-and-recreate.
   Index: `create index ix_kpi_value_alerts on kpi_value (period_month) where severity <> 'OK'`.
2. **`kpi_value` keeps only the active upload's KPIs**, with `site_id` and `period_month` copied in, so the
   dashboard reads one small table without joins: `unique (kpi_id, site_id, period_month)`,
   index `(kpi_id, period_month)`.
3. **One threshold per KPI** (`kpi_threshold`, 1:1) with a `direction`, so "too low" KPIs (e.g. humidity) work too.
4. **`template_site`** added for BR-13 (which sites are expected to upload which template).
5. **`column_key`** is the stable key inside `row_values` JSONB; headers (AR/EN) can be relabeled without touching stored rows.
6. **Sessions** use Spring Session JDBC's standard tables (`spring_session`, `spring_session_attributes`), created by our own Flyway migration (copied from Spring Session's PostgreSQL schema script).

Row size check for NFR-01: 13 sites × 24 months × 3,000 rows ≈ **936,000 `data_row` rows**, but the dashboard reads
`kpi_value`: 13 × 24 × ~5 KPIs ≈ **1,560 rows**. That is why precomputing KPIs makes < 2 s easy.

## Migration plan (each file is created in the feature that first needs it)

| File | Content | Created in |
|---|---|---|
| `V1__company_users_sites.sql` | `company_settings`, `app_user`, `site`, `user_site` | F1 |
| `V2__spring_session.sql` | Spring Session JDBC tables | F1 |
| `V3__audit_log.sql` | `audit_log` | F1 (first audited action: user changes, BR-09) |
| `V4__site_and_company_checks.sql` | DB checks on `site` (upper-case code, pattern, name/city lengths) and `company_settings` names (F2 D-2) | F2 |
| `V5__dataset_templates.sql` | `dataset_template`, `template_column`, `template_site`, `kpi_definition`, `kpi_threshold` | F3 |
| `V6__uploads_and_rows.sql` | `upload` + partial unique index, `data_row` | F4 |
| `V7__kpi_values.sql` | `kpi_value` with roll-up parts (F5 D-1) + indexes | F4 |

Version numbers follow the order files are **created**, because Flyway applies them in version order and
refuses a lower version added after a higher one was applied. (T0 runs Flyway with no migrations yet.)

**Seed data** is separate from the schema: `backend/src/main/resources/db/seed/` (13 warehouses, Climate and
Branch Sales templates, 24 months of rows, demo users), loaded only in the `local` and `demo` profiles.
