# Plan F3: dataset templates

- **Date:** 2026-12-19 · **Status:** Autopilot (plans by Claude, reviewed with the feature)
- **Spec:** `docs/specs/F3-dataset-templates.md` (Approved, D-1…D-11) · **Backlog:** F3.1a, F3.1b, F3.2, F3.3 (16 h)
- **Branches:** stacked on `feat/F2.3-sites-company-screens`
- **Production rules:** every rule in the pure domain *and*, where SQL can express it, as a DB constraint; one
  transaction per change with its audit entry and the template row lock; no client string ever used as SQL.

## F3.1a — V5 migration + pure domain (unit tests only)

| File | Change |
|---|---|
| `db/migration/V5__dataset_templates.sql` | `dataset_template` (names 1–120, case-insensitive unique per language, `locked`, timestamps); `template_column` (key pattern, headers 1–80, type, required, unit ≤ 20, min/max only for NUMBER, min ≤ max, key unique per template **deferrable** so a save may swap keys); `template_site`; `kpi_definition` (code pattern, names 1–80, aggregation, row limit present iff PCT_OUTSIDE, code unique per template deferrable, column FK `on delete restrict`); `kpi_threshold` (F7, `on delete cascade`) |
| `datasets/domain/ColumnType`, `Aggregation`, `CompareOp` | Enums matching the contract |
| `datasets/domain/TemplateColumn`, `KpiDefinition` | Records (id null = new) |
| `datasets/domain/HeaderName` | `normalize`: NFC, trim, collapse spaces, lower-case (`Locale.ROOT`) — reused by F4 for BR-03 (D-7) |
| `datasets/domain/TemplateDefinition` | `parse(...)`: trims, then every rule of spec §2 at once with field paths (`columns[2].key`): limits 50/20 (D-9), keys/codes, `DUPLICATE_KEY`, headers incl. `FORMULA_PREFIX` and `DUPLICATE_HEADER` across both languages, `MIN_MAX_NUMBER_ONLY`, `MIN_GREATER_THAN_MAX`, `ONE_DATE_COLUMN` (D-3), `UNKNOWN_COLUMN`, `NUMBER_COLUMN_REQUIRED`, `ROW_LIMIT_REQUIRED` / `ROW_LIMIT_NOT_ALLOWED` |
| `datasets/domain/ColumnLock` | `diff(stored, requested)`: on a locked template the set of columns, `key`, `type`, `unit` must not change (D-1) → `LOCKED` problems naming each field |

## F3.1b — templates API, lock, event, audit
`TemplateAdminService` (create/update; template row lock `select … for update`; `UNKNOWN_ID`; `DUPLICATE` names;
`TEMPLATE_LOCKED` with `errors[]`; sites must be active when newly assigned; audit `TEMPLATE_CREATED` /
`TEMPLATE_UPDATED` with a change summary; publishes `TemplateKpisChanged` for KPI changes on locked templates, D-2),
`TemplateQueries` (list with counts, get; `siteIds` filtered by BR-05, D-5; `isAssigned`), `TemplateLocks`
(`lockForUpload`, `lockForChange`, D-6), JDBC repository (aggregate save: update/insert/delete children in one
transaction), `TemplateController` (`GET/POST /api/templates`, `GET/PUT /api/templates/{id}`), `AdminEndpoints`,
contract + conventions (field codes, `TEMPLATE_NOT_ASSIGNED`).

## F3.2 — empty Excel template (US-05)
Apache POI `poi-ooxml` (named in the architecture; pinned in the version catalog), `XSSFWorkbook` (D-11): one header
row in the chosen language (string cells, never formulas), bold + frozen, widths, TEXT columns as text format, DATE
columns `yyyy-mm-dd`, RTL sheet for Arabic; `GET /api/templates/{id}/excel-template?lang=` with a safe file name.

## F3.3 — frontend S-04
Templates list (counts, locked tag, downloads), editor (names, columns, KPIs with live sentence, sites), locked state,
copy as new, server field errors on their inputs; AR/EN; Vitest.
