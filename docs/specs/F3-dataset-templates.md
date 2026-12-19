# Spec F3 — Dataset templates

- **Release:** 1.0     **Status:** In review (2026-12-19; F3.1a–F3.3b built, PRs open)
- **Traces to:** G-1, G-2 · US-04, US-05 · BR-03, BR-05, BR-09, BR-10, BR-11, BR-13 · NFR-03 · S-04 · ADR-004
- **Sources:** business doc v0.2 §5 F3, data-model (`dataset_template`, `template_column`, `template_site`,
  `kpi_definition`, `kpi_threshold`), api-conventions, `api/openapi.yaml` (templates), threat model (formula injection),
  backlog F3.1–F3.3
- **Depends on:** F1.3 (`AuditService`), F2.1 (`SiteQueries` for site ids; migration numbering, F2 D-2)

## 1. Goal
An admin describes a monthly file once (its columns, the KPIs to compute and the sites that must send it), and
uploaders download an empty Excel file with exactly the right headers, so F4 can validate every upload against it.

## 2. User stories & acceptance criteria

### Stories (from the business doc)
- **US-04** As an admin, I define a dataset template: name, columns (name, type: number/date/text, required, unit,
  min/max), and the KPIs to compute (avg/min/max/sum/count over a column, % of rows outside a **row limit**, e.g.
  "% of rows with temperature > 30"), and the **sites assigned** to the template (the sites expected to upload it).
  A *row limit* belongs to a KPI definition and is checked per row; a *KPI threshold* (F7) is checked on the KPI result.
- **US-05** As an uploader, I download an empty Excel template for a dataset so my file always has the right columns.

The business doc has no Gherkin for F3; everything below is added in this spec.

### Gherkin
```gherkin
Feature: Define a template (US-04)

  Scenario: Admin creates the Climate template
    When the admin creates template "Climate" / "المناخ" with columns
      | key           | headerEn         | headerAr            | type   | required | unit | min | max |
      | reading_date  | Date             | التاريخ             | DATE   | yes      |      |     |     |
      | temperature_c | Temperature (°C) | درجة الحرارة (°م)   | NUMBER | yes      | °C   | -30 | 70  |
      | humidity_pct  | Humidity (%)     | الرطوبة (%)         | NUMBER | yes      | %    | 0   | 100 |
    And KPIs
      | code          | aggregation | column        | row limit |
      | avg_temp      | AVG         | temperature_c |           |
      | pct_temp_hot  | PCT_OUTSIDE | temperature_c | GT 30     |
    And assigned sites [WH-01 … WH-13]
    Then she gets 201 with locked = false
    And "TEMPLATE_CREATED" is audited (BR-09)

  Scenario: Invalid definition shows every problem at once
    When the admin saves a template where
      | problem                                           |
      | two columns have key "temp"                       |
      | a KPI uses AVG over a TEXT column                 |
      | a PCT_OUTSIDE KPI has no row limit                |
      | a column has min 50 and max 10                    |
    Then 400 "VALIDATION_FAILED" with one error per problem, each with its field path (e.g. "columns[2].key")

  Scenario: Headers must be different in both languages (BR-03)
    When column 1 has headerEn "Humidity" and column 2 has headerAr "humidity " (same after normalising)
    Then 400 "VALIDATION_FAILED" with "DUPLICATE_HEADER" on "columns[1].headerAr"

Feature: Column lock (BR-11)

  Scenario: Columns lock after the first upload
    Given "Climate" has at least one upload
    When the admin removes, adds or retypes a column
    Then 409 "TEMPLATE_LOCKED" listing the locked fields that changed
    And nothing is saved

  Scenario: Labels, KPIs and sites stay editable on a locked template
    Given "Climate" is locked
    When the admin changes a header label, a column's min/max, a KPI name, adds a KPI and assigns site WH-14
    Then she gets 200 and "TEMPLATE_UPDATED" is audited
    And KPI values of stored months are recalculated for the added or changed KPI (D-2, done by F4's listener)

  Scenario: First upload and a column change at the same moment
    Given "Climate" has no uploads
    When the first upload and a column change arrive at the same time
    Then one of them waits for the other (row lock), and either the change is saved before the upload validates
      or the change gets 409 "TEMPLATE_LOCKED" (D-6)

Feature: Who sees templates

  Scenario Outline: Only admins change templates
    When <who> calls <endpoint>
    Then the answer is <status>
    Examples:
      | who       | endpoint                                   | status |
      | anonymous | GET /api/templates                         | 401    |
      | VIEWER    | GET /api/templates                         | 200    |
      | UPLOADER  | GET /api/templates/1/excel-template        | 200    |
      | UPLOADER  | POST /api/templates                        | 403    |
      | VIEWER    | PUT /api/templates/1                       | 403    |
      | ADMIN     | POST /api/templates                        | 201    |

  Scenario: Non-admins only see their own sites in a template's site list (BR-05)
    Given "sara" is assigned to WH-03 and "Climate" is assigned to WH-01 … WH-13
    When she gets the template
    Then siteIds is [WH-03's id]

Feature: Empty Excel template (US-05)

  Scenario: Download in English
    When sara downloads the "Climate" template with lang=en
    Then she gets an .xlsx whose first sheet has row 1 = "Date", "Temperature (°C)", "Humidity (%)"
    And no other rows

  Scenario: Download in Arabic
    When she downloads it with lang=ar
    Then row 1 has the Arabic headers and the sheet is right-to-left
    And uploading that file filled in is accepted by F4 (BR-03 accepts either language)
```

### Other edge cases covered
| Case | Behaviour |
|---|---|
| Column `key` missing in the request | Required by the contract; the editor generates it from the English header (`Temperature (°C)` → `temperature_c`) and the admin can change it while the template is unlocked |
| Key or KPI code outside `^[a-z][a-z0-9_]{0,39}$` | 400 on that field |
| Two KPIs with the same code | 400 `DUPLICATE_KEY` on the second |
| Header blank, > 80 characters, or starting with `=`, `+`, `-`, `@` | 400 (`NotBlank` / `Size` / `FORMULA_PREFIX`; threat model: formula injection) |
| Header uniqueness | Normalised (trim, collapse spaces, lower-case, Unicode NFC) and compared across **both** languages of **all** columns; the same normaliser is reused by F4 for BR-03 (D-7) |
| `min`/`max` on a DATE or TEXT column | 400 `MIN_MAX_NUMBER_ONLY` |
| `min` > `max` | 400 `MIN_GREATER_THAN_MAX` |
| More than one DATE column | 400 `ONE_DATE_COLUMN` (D-3) |
| No DATE column | Allowed; then BR-10 has nothing to check |
| AVG / MIN / MAX / SUM / PCT_OUTSIDE over a non-NUMBER column | 400 `NUMBER_COLUMN_REQUIRED` |
| COUNT | Any column; counts rows where that column has a value |
| PCT_OUTSIDE without `rowLimitOp` + `rowLimitValue`, or another aggregation with them | 400 `ROW_LIMIT_REQUIRED` / `ROW_LIMIT_NOT_ALLOWED` |
| KPI points at a key that isn't a column | 400 `UNKNOWN_COLUMN` |
| Empty cells and KPIs | Empty values are skipped by every aggregation; PCT_OUTSIDE divides by rows that have a value. If no row has a value, the KPI has no value that month (F4 stores none) |
| Template with no KPIs | Allowed (data is still validated and stored) |
| > 50 columns or > 20 KPIs | 400 `TOO_MANY` on `columns` / `kpis` (D-9) |
| `id` of a column/KPI that belongs to another template | 400 `UNKNOWN_ID` |
| Unknown or inactive site in `siteIds` | 400 on `siteIds`. An already assigned site that was later deactivated may stay (BR-13 ignores inactive sites) |
| Template name taken (any case, either language) | 409 `DUPLICATE` (D-8) |
| `PUT` / `GET` / excel-template for a missing id | 404 `NOT_FOUND` |
| Retiring a template | No `DELETE` and no active flag in 1.0: unassign all sites. Then it isn't expected anywhere and can't receive uploads (D-4) |
| Changing columns of a locked template | Create a new template; the editor's "Copy as new template" button pre-fills the form (client-side, no endpoint) |
| `lang` missing on the Excel download | English |
| TEXT column values such as `00123` in the downloaded file | TEXT columns are formatted as text in the sheet, so Excel keeps leading zeros |

## 3. Business rules

| Rule | Where it is enforced |
|---|---|
| **US-04 definition rules** | `datasets.domain.TemplateDefinition.validate()`: pure function returning **all** problems with field paths (keys, headers, types, min/max, KPI/column fit, row limits, limits D-9). Unit tests only. DB keeps the last guard: unique `(template_id, column_key)`, unique `(template_id, code)`, `check` on type / aggregation / row-limit consistency (§6). |
| **BR-03** header matching (prepared here) | `datasets.domain.HeaderName.normalize()`: trim, collapse inner whitespace, lower-case (`Locale.ROOT`), Unicode NFC. Used for the uniqueness check now and by F4's header matcher, so both agree (D-7). |
| **BR-05** site lists | `GET /templates` and `GET /templates/{id}` filter `siteIds` to the user's visible sites (ADMIN: all). Templates themselves are visible to every signed-in user (D-5). |
| **BR-09** audit | `TEMPLATE_CREATED`, `TEMPLATE_UPDATED` (summary of what changed: names, columns added/removed/changed, KPIs added/changed/removed, sites added/removed) in the same transaction. |
| **BR-10** dates in the month (prepared here) | At most one DATE column (D-3); it's the one F4 checks. |
| **BR-11** column lock | `dataset_template.locked` (D-6). `TemplateAdminService.update` locks the template row (`select … for update`), and if `locked`, compares the stored and requested columns: the set of columns (by id), `key`, `type` and `unit` must be unchanged (D-1). Otherwise 409 `TEMPLATE_LOCKED` with `errors[]` naming each locked field. `datasets.application.TemplateLocks.lockForUpload(templateId)` is called by F4 inside the upload transaction (same row lock) and sets `locked = true`. |
| **BR-04 + BR-11** KPI edits on a locked template | Allowed (BR-11 keeps KPIs editable). `datasets` publishes `TemplateKpisChanged(templateId, added, changed, removed)` inside the transaction; F4's analytics listener recalculates stored KPI values for those KPIs, so nothing stays stale (BR-04). Before F4 exists, no template can be locked, so nothing needs recalculating (D-2). |
| **BR-13** expected sites | `template_site` rows. Also used by F4: uploads only for sites assigned to the template, 409 `TEMPLATE_NOT_ASSIGNED` (D-4). |
| Formula injection (threat model) | Headers can't start with `= + - @`; the Excel writer writes headers as **string** cells (never formulas). |

## 4. UX

### S-04 Templates list (`/templates`)
- Everyone signed in sees it (uploaders and viewers need the download); "Create template" and "Edit" only for ADMIN.
- Table: name (UI language), columns count, KPIs count, sites count, "Locked" tag, actions: Download (EN / AR), Edit.
- States: loading skeleton · empty ("No templates yet." + "Create template" for admins) · error banner · data.

### S-04 Template editor (`/templates/new`, `/templates/:id/edit`, ADMIN only)
Three sections on one page, Save at the bottom (one `PUT` with the whole template):
1. **Names:** English, Arabic.
2. **Columns:** one row per column: English header, Arabic header, key (auto from the English header, editable
   while unlocked), type, required, unit, min, max (only for NUMBER), move up/down, remove. "Add column".
3. **KPIs:** code, English name, Arabic name, column (dropdown of this template's columns), aggregation (only the
   ones that fit the column's type), row limit operator + value (only for PCT_OUTSIDE), unit (pre-filled from the
   column; `%` for PCT_OUTSIDE). A live sentence: "Percentage of rows where Temperature (°C) > 30".
4. **Sites:** multi-select of active sites, with "select all".
- **Locked state:** banner "This template has uploads, so its columns are locked. Labels, limits, KPIs and sites can
  still change. To change columns, copy it as a new template." Key, type, unit, add/remove column are disabled.
  "Copy as new template" opens `/templates/new` pre-filled.
- Errors from the server (`errors[].field` like `columns[2].key`) are shown next to the matching input.
- PrimeVue: `DataTable` (list), `InputText`, `InputNumber`, `Select`, `MultiSelect`, `ToggleSwitch`, `Message`,
  `Button` (checked with the PrimeVue MCP in F3.3).

### RTL notes
- Keys and KPI codes are always `dir="ltr"`; Arabic headers/names always `dir="rtl"`; English always `dir="ltr"`.
- Numbers in min/max/row limit stay LTR inside Arabic sentences (Session 3B bidi rule: wrap number + unit in `dir="ltr"`).
- The Arabic Excel download has a right-to-left sheet.

### Copy (en / ar)
| Key | English | العربية |
|---|---|---|
| `templates.title` | Templates | القوالب |
| `templates.create` | Create template | إنشاء قالب |
| `templates.columns` / `templates.kpis` / `templates.sites` | Columns / KPIs / Sites | الأعمدة / المؤشرات / المواقع |
| `templates.locked` | Locked | مقفل |
| `templates.lockedBanner` | This template has uploads, so its columns are locked. Labels, limits, KPIs and sites can still change. To change columns, copy it as a new template. | هذا القالب لديه ملفات مرفوعة، لذلك أعمدته مقفلة. يمكن تغيير التسميات والحدود والمؤشرات والمواقع. لتغيير الأعمدة، انسخه كقالب جديد. |
| `templates.copyAsNew` | Copy as new template | نسخ كقالب جديد |
| `templates.download` | Download empty file | تنزيل ملف فارغ |
| `columnType.NUMBER` / `DATE` / `TEXT` | Number / Date / Text | رقم / تاريخ / نص |
| `aggregation.AVG` / `MIN` / `MAX` / `SUM` / `COUNT` / `PCT_OUTSIDE` | Average / Minimum / Maximum / Sum / Count / % of rows outside a limit | المتوسط / الأدنى / الأعلى / المجموع / العدد / نسبة الصفوف خارج الحد |
| `templates.kpiSentence` | Percentage of rows where {column} {op} {value} | نسبة الصفوف التي يكون فيها {column} {op} {value} |
| `errors.TEMPLATE_LOCKED` | Columns can't change after the first upload. Copy it as a new template instead. | لا يمكن تغيير الأعمدة بعد أول رفع. انسخه كقالب جديد بدلاً من ذلك. |
| `fieldErrors.DUPLICATE_HEADER` | Another column already uses this header (in English or Arabic). | عمود آخر يستخدم هذا العنوان (بالعربية أو الإنجليزية). |
| `fieldErrors.NUMBER_COLUMN_REQUIRED` | This calculation needs a number column. | هذا الحساب يحتاج إلى عمود رقمي. |

## 5. API changes (update `api/openapi.yaml` first, then `pnpm -C frontend gen:api`)

Existing operations used: `GET/POST /templates`, `GET/PUT /templates/{templateId}`,
`GET /templates/{templateId}/excel-template`.

| Change | Why |
|---|---|
| `TemplateSummary`: add `siteIds` (filtered by BR-05), `columnCount`, `kpiCount` | Upload page picks templates for a site; list shows counts without loading each template |
| `GET /templates/{id}`, `PUT`, `POST`, excel-template: add `401`; `PUT`/`POST`: `409` = `DUPLICATE` or `TEMPLATE_LOCKED` | No session; conflicts |
| `TemplateColumn.id` / `KpiDefinition.id`: "present = existing item of this template; absent = new; existing items missing from the request are removed" | Update semantics |
| `PUT /templates/{id}` description: what may change when `locked` (D-1) | BR-11 |
| excel-template: `Content-Disposition: attachment; filename="template-<id>-<slug>.xlsx"`; `lang` default `en` | US-05 |
| `api-conventions.md`: template field codes `DUPLICATE_KEY`, `DUPLICATE_HEADER`, `FORMULA_PREFIX`, `MIN_MAX_NUMBER_ONLY`, `MIN_GREATER_THAN_MAX`, `ONE_DATE_COLUMN`, `NUMBER_COLUMN_REQUIRED`, `ROW_LIMIT_REQUIRED`, `ROW_LIMIT_NOT_ALLOWED`, `UNKNOWN_COLUMN`, `UNKNOWN_ID`, `TOO_MANY`; `TEMPLATE_LOCKED` carries `errors[]` with code `LOCKED`; new 409 `TEMPLATE_NOT_ASSIGNED` (used by F4, D-4) | Stable codes for the UI |

### Role matrix (F3 endpoints)
| Endpoint | anonymous | VIEWER | UPLOADER | ADMIN |
|---|---|---|---|---|
| `GET /templates`, `GET /templates/{id}`, `GET /templates/{id}/excel-template` | 401 | ✔ (siteIds filtered) | ✔ (siteIds filtered) | ✔ |
| `POST /templates`, `PUT /templates/{id}` | 401 | 403 | 403 | ✔ |

## 6. Data changes (Flyway)

| File | Content | Task |
|---|---|---|
| `V5__dataset_templates.sql` (V5 after F2 D-2) | `dataset_template` (names, `locked boolean not null default false`, `created_at`, `updated_at`; unique indexes on `lower(name_en)` and `lower(name_ar)`); `template_column` (FK, `position`, `column_key`, headers, `type check in (...)`, `required`, `unit`, `min_value`/`max_value numeric`, `check (min_value <= max_value)`, unique `(template_id, column_key)`); `template_site` (PK `(template_id, site_id)`, FKs, index on `site_id`); `kpi_definition` (FK template, FK `column_id` → `template_column` **on delete restrict**, `code`, names, `aggregation check in (...)`, `row_limit_op`, `row_limit_value`, `unit`, unique `(template_id, code)`, `check ((aggregation = 'PCT_OUTSIDE') = (row_limit_op is not null and row_limit_value is not null))`); `kpi_threshold` (PK/FK `kpi_id` **on delete cascade**, `direction`, values; used by F7) | F3.1a |

Module ownership: all five tables belong to `datasets` (F7's thresholds API lives in `analytics` and goes through
`datasets.application`, or the table moves in F7's spec; decided there).

**Seed:** none here. Climate and Branch Sales templates come with the demo seed in F5.2.

## 7. Tasks (each ≤ 1 PR, < 400 lines; backlog IDs)

- [ ] **F3.1a** (split of F3.1, D-10) V5 migration; `datasets` domain: `TemplateDefinition` + `validate()` (all rules
  of §2 edge cases), `HeaderName.normalize()`, `ColumnLock.diff(stored, requested)` (BR-11 rules); unit tests only,
  plus the migration test.
- [ ] **F3.1b** Templates API: create / get / list / update, `TemplateAdminService` with the row lock, `TEMPLATE_LOCKED`
  with `errors[]`, `DUPLICATE`, `TemplateLocks.lockForUpload`, `TemplateKpisChanged` event, BR-05 `siteIds` filter,
  audit entries, contract update. Integration + role-matrix tests.
- [ ] **F3.2** Empty Excel template (US-05): POI `XSSFWorkbook` (one header row, D-11), headers as string cells, bold
  frozen header row, column widths, TEXT columns formatted as text, DATE columns `yyyy-mm-dd`, RTL sheet for `ar`.
  Test reads the file back with POI.
- [ ] **F3.3** Frontend: S-04 list + editor (columns, KPIs, sites), live KPI sentence, locked state, copy as new,
  server errors on fields, downloads. Vitest. If the plan shows > 400 lines, split into list+download and editor.

Order: F3.1a → F3.1b → F3.2 → F3.3 (F3.2 can go right after F3.1b).

## 8. Test plan

| Level | Tests (names carry IDs) |
|---|---|
| **Unit (domain, no Spring)** | `US04_validClimateTemplatePasses`, `US04_allProblemsReportedAtOnce`, `US04_duplicateKeyRejected`, `BR03_headersUniqueAcrossBothLanguagesAfterNormalising`, `BR03_normalizeTrimsCollapsesLowerCasesNfc`, `US04_formulaPrefixInHeaderRejected`, `US04_minMaxOnlyForNumbers`, `US04_minGreaterThanMaxRejected`, `BR10_atMostOneDateColumn`, `US04_numericAggregationNeedsNumberColumn`, `US04_countWorksOnAnyColumn`, `US04_rowLimitOnlyForPctOutside`, `US04_kpiUnknownColumnRejected`, `US04_limitsOf50ColumnsAnd20Kpis`, `BR11_lockedDiffAllowsLabelsMinMaxOrder`, `BR11_lockedDiffRejectsAddRemoveRetypeRekeyUnit` |
| **Integration (Testcontainers PostgreSQL)** | `US04_createAndGetRoundTrip_auditedTEMPLATE_CREATED`, `US04_duplicateNameAnyCaseIs409`, `US04_updateRemovesMissingColumnsAndKpis`, `US04_idFromAnotherTemplateRejected`, `BR11_lockedTemplateColumnChangeIs409_nothingSaved`, `BR11_lockedTemplateLabelsKpisSitesEditable`, `BR11_lockForUploadAndUpdateAreSerialized` (two transactions, row lock), `BR04_kpiChangeOnLockedTemplatePublishesEvent`, `BR05_siteIdsFilteredForNonAdmins`, `BR09_templateChangesAudited`, V5 applies and its checks reject a PCT_OUTSIDE KPI without a row limit |
| **Excel (F3.2)** | `US05_englishHeadersInRow1Only`, `US05_arabicHeadersAndRtlSheet`, `US05_headersAreStringCellsNotFormulas`, `US05_textColumnsFormattedAsText` |
| **Security** | F3 rows in the role-matrix test (§5) |
| **Frontend (Vitest)** | key generated from English header; aggregation list filtered by column type; row limit only for PCT_OUTSIDE; KPI sentence; locked state disables key/type/unit/add/remove; `columns[2].key` server error shows on that input; "copy as new" pre-fills without ids |
| **Manual (DoD)** | Create Climate, download EN and AR files and open them in Excel, edit a locked template (after F4), in both languages |

## 9. Learning goals (easy mode)
- **Tech I'll learn:** validating a whole object and returning every error at once; field paths in problem+json;
  database row locks (`select … for update`) to stop a race; domain events between Modulith modules (and why they
  avoid a dependency cycle); writing Excel with Apache POI; text normalisation (NFC) for Arabic.
- **The part I'll write myself:** optional in P1. Good candidate: `HeaderName.normalize()` and its unit tests.

## 10. Decisions (all approved as recommended on 2026-12-18)

| ID | Question | Decision (approved, one-line reason) | Alternative not taken |
|---|---|---|---|
| **D-1** | BR-11 says "no add/remove/retype". What else is frozen on a locked template? | **Frozen: the set of columns, `key`, `type`, `unit`. Editable: headers, required, min/max, order, names, KPIs, sites:** a unit change (°C → °F) changes the meaning of stored numbers; the rest only affects labels or future checks. | Freeze everything about columns (safer but blocks fixing a typo in min/max) |
| **D-2** | KPIs stay editable after uploads (BR-11), but stored KPI values would go stale (BR-04). | **Allow add/change/remove; `datasets` publishes `TemplateKpisChanged` and F4's listener recalculates stored values from the raw rows in the same transaction:** keeps BR-04 true and needs no module cycle. | Only labels editable on locked KPIs (less work, but "KPIs stay editable" becomes misleading) |
| **D-3** | What if a template has two DATE columns (BR-10)? | **At most one DATE column in 1.0; it's the reading date BR-10 checks:** removes the "which date?" question. | Several DATE columns with a flag for the one BR-10 checks (more UI and rules) |
| **D-4** | Can a site upload a template it isn't assigned to? | **No: 409 `TEMPLATE_NOT_ASSIGNED` in F4; unassigning all sites retires a template:** keeps "expected sites" (BR-13) and real uploads consistent, and gives a retire path without a new flag. | Any site can upload any template (assignment only feeds BR-13) |
| **D-5** | Who sees which templates? | **Every signed-in user sees all templates; `siteIds` is filtered to their own sites (BR-05):** templates hold no site data, and the upload page filters by site anyway. | Non-admins see only templates assigned to their sites (more filtering, little gain) |
| **D-6** | How does `datasets` know a template has uploads? Asking `ingestion` would create a cycle (`ingestion` already needs `datasets`). | **A `locked` column set by `TemplateLocks.lockForUpload()`, which F4 calls inside the upload transaction, with a row lock shared with template updates:** no cycle, and it also closes the first-upload race. | `datasets` counts uploads through an `ingestion` service (cycle; Modulith test fails) |
| **D-7** | How are headers compared (BR-03)? | **One normaliser in `datasets.domain` (trim, collapse spaces, lower-case, NFC), unique across both languages; F4 reuses it:** the editor and the upload can never disagree. | Separate rules in F3 and F4 (risk of drift) |
| **D-8** | Template names unique? | **Yes, case-insensitive, per language → 409 `DUPLICATE`:** two "Climate" templates would confuse every picker. | Allow duplicates |
| **D-9** | Size limits for a template? | **≤ 50 columns, ≤ 20 KPIs:** bounds the JSONB row size and the editor; real templates need far less. | No limits |
| **D-10** | F3.1 (migration + domain rules + API + lock + audit) is likely > 400 lines. | **Split into F3.1a (migration + pure domain) and F3.1b (API + lock + audit), same 6 h:** same reason as F1 D-5. | One PR |
| **D-11** | The backlog says SXSSF (streaming) for the Excel download. | **Plain `XSSFWorkbook`:** the file has one header row; streaming only pays off for big files (F4 reads, it never writes). No Excel data-validation rules in 1.0 (the server validates anyway). | SXSSF as written (works, but more setup for nothing) |

No ADR needed: D-6 is the interesting one architecturally, but it applies ADR-001's module rule rather than changing it.
