# Spec F4 — Upload & validation

- **Release:** 1.0     **Status:** In review (built 2026-12-23; approved 2026-12-18)
- **Traces to:** G-1, G-2 · US-06, US-07, US-08 · BR-01, BR-02, BR-03, BR-04, BR-05, BR-06, BR-07, BR-08, BR-09, BR-10,
  BR-11 · NFR-02, NFR-03 · S-03 · ADR-001, ADR-004
- **Sources:** business doc v0.2 §5 F4 (+ risk ranking #1), architecture §6 (upload flow), data-model (`upload`,
  `data_row`, `kpi_value`), api-conventions (row error codes), `api/openapi.yaml` (uploads), threat model (DoS, CSRF,
  Tampering), test strategy (risk → test map), backlog F4.1–F4.5
- **Depends on:** F2 (`SiteQueries.requireActive`, `CompanySettingsService.zone()`, multipart limit), F3
  (`TemplateLocks.lockForUpload`, `HeaderName.normalize`, `TemplateKpisChanged`, `template_site`)

## 1. Goal
A site uploader sends one Excel/CSV file for one site, template and month; the server checks every row, and either
stores all of it (replacing that month's earlier version, which stays in history) and recalculates the KPIs, or stores
nothing and lists every error with row, column and reason.

## 2. User stories & acceptance criteria

### Stories (from the business doc)
- **US-06** As an uploader, I upload an `.xlsx` or `.csv` file for one site, one dataset and one month.
- **US-07** As an uploader, if the file has errors, I see a list of every error with row, column and reason, and nothing is saved.
- **US-08** As an uploader, I can replace an upload for the same site/dataset/month; the dashboard updates and the old
  version is kept in history.

### Gherkin (business doc)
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
F1's "Uploader only sees assigned sites" scenario is re-tested here on the upload page (F4.5).

### Gherkin added in this spec
```gherkin
Feature: Accepted upload (US-06)

  Scenario: Valid xlsx
    Given sara is an Uploader for WH-03 and "Climate" is assigned to WH-03
    When she uploads climate-valid.xlsx (3,000 rows) for WH-03 / Climate / 2026-10
    Then she gets 201 with version 1, rowCount 3000, replacedPrevious = false
    And the KPI values for WH-03 / 2026-10 are stored with their severity (BR-04, BR-06)
    And "UPLOAD_ACCEPTED" is audited without any cell values (BR-09)
    And the template is now locked (BR-11)

  Scenario: Valid CSV with a BOM, Arabic headers
    When she uploads sales-utf8-bom.csv whose headers are in Arabic
    Then she gets 201 (BR-02 UTF-8 ± BOM, BR-03 either language)

Feature: All-or-nothing (US-07, BR-02)

  Scenario: Every error is listed, nothing is saved
    When she uploads a file with errors in rows 15, 200 and 2,999
    Then she gets 422 "UPLOAD_VALIDATION_FAILED" with three errors, each with row, column, code and the bad value
    And no upload, row or KPI value was written, and the template is not locked

  Scenario: Header problems are reported before row checks (BR-03)
    When the file has a header "Temp" instead of "Temperature (°C)" and an extra column "Notes"
    Then 422 with "HEADER_MISSING" for "Temperature (°C)" and "HEADER_UNKNOWN" for "Notes"
    And no row errors (rows aren't checked when the headers are wrong)

  Scenario: Date outside the month (BR-10)
    Given the company time zone is Africa/Cairo
    When the 2026-10 file has a row dated 2026-11-01
    Then 422 with "DATE_OUTSIDE_MONTH" on that row

  Scenario: Too many rows (BR-02)
    When the file has 50,001 data rows
    Then 422 with one error "TOO_MANY_ROWS" and parsing stops there

  Scenario: Too big (BR-02)
    When the file is larger than 10 MB
    Then 413 "FILE_TOO_LARGE"

  Scenario Outline: Wrong file type (BR-02)
    When she uploads <file>
    Then 415 "UNSUPPORTED_FILE_TYPE"
    Examples:
      | file                                         |
      | an old .xls file                             |
      | a .pdf renamed to .xlsx                      |
      | a password-protected .xlsx                   |
      | a .csv saved in Windows-1256 (Arabic ANSI)   |

Feature: Replace a month (US-08, BR-01, BR-04)

  Scenario: Re-upload supersedes the old version in one transaction
    Given WH-03 / Climate / 2026-10 has version 1 (ACTIVE)
    When sara uploads a corrected file for the same month
    Then version 2 is ACTIVE and version 1 is SUPERSEDED, with its rows kept read-only
    And the KPI values and alerts for that month are the new file's only (BR-04, BR-06)
    And "UPLOAD_REPLACED" is audited
    And GET /api/uploads/{id}/history lists v2 then v1 with uploader names and times

  Scenario: A rejected re-upload changes nothing
    Given version 1 is ACTIVE
    When the corrected file has an error
    Then 422, version 1 stays ACTIVE and its KPIs are unchanged

  Scenario: Two uploads for the same month at the same moment
    When two valid files for WH-03 / Climate / 2026-10 arrive together
    Then both succeed one after the other (template row lock), the later one is ACTIVE, both are in history

Feature: Who may upload (BR-05, BR-08, F3 D-4)

  Scenario Outline: Upload checks before the file is read
    When <who> uploads for <target>
    Then the answer is <status> <code>
    Examples:
      | who                   | target                                 | status | code                  |
      | anonymous             | WH-03 / Climate                        | 401    | NOT_AUTHENTICATED     |
      | VIEWER                | WH-03 / Climate                        | 403    | ACCESS_DENIED         |
      | UPLOADER for WH-03    | WH-05 / Climate                        | 403    | SITE_NOT_ASSIGNED     |
      | UPLOADER for WH-03    | WH-999 (doesn't exist)                 | 403    | SITE_NOT_ASSIGNED     |
      | UPLOADER for WH-07    | WH-07 (deactivated) / Climate          | 409    | SITE_INACTIVE         |
      | UPLOADER for WH-03    | WH-03 / Sales (not assigned to WH-03)  | 409    | TEMPLATE_NOT_ASSIGNED |
      | ADMIN                 | any active site / assigned template    | 201    |                       |

  Scenario: Upload page offers only what the user may use
    Given sara is an Uploader assigned to "Warehouse 03"
    When she opens the upload page
    Then she can only choose "Warehouse 03", and only templates assigned to it
```

### Other edge cases covered
| Case | Behaviour |
|---|---|
| Row numbers | The file's own row numbers: header = row 1, first data row = row 2, so "Row 15" is row 15 in Excel |
| Fully empty rows (anywhere) | Skipped; numbering keeps the file's numbers (D-7) |
| Only a header row, no data | 422 `NO_ROWS` (a month with no data is not an upload) |
| Empty file / no header row | 422 `HEADER_MISSING` for every template column |
| Header in either language, mixed per column, extra spaces or different case | Accepted (BR-03, shared normaliser from F3 D-7) |
| The same header twice | 422 `HEADER_DUPLICATE` |
| Optional column missing from the file | 422 `HEADER_MISSING`: every template column must be present; its cells may be empty (D-5) |
| Columns in a different order than the template | Accepted (matched by header) |
| Number formats | `.` decimal point; Arabic-Indic digits (`٢٣٫٥`) normalised; leading/trailing spaces trimmed; no thousands separators (`1,234` → `NOT_A_NUMBER`); xlsx numeric cells read as numbers (D-4) |
| Date formats | Real Excel date cells, or text `yyyy-MM-dd`; a date-time keeps only its date (Excel has no time zone, the value is the site's local date); anything else → `NOT_A_DATE` with the expected format (D-4) |
| Text longer than 500 characters | 422 `TEXT_TOO_LONG` |
| Text starting with `= + - @` | Stored as plain text (it's data); escaped wherever it's exported or rendered (threat model) |
| xlsx cell with a formula | The cached result is used; no cached result → treated as empty |
| xlsx with several sheets | Only the first sheet in the workbook's order (BR-02); others ignored |
| Strict OOXML xlsx | 415 `UNSUPPORTED_FILE_TYPE` with "save as normal Excel workbook" |
| CSV separated by `;` (European Excel) | 422 `WRONG_DELIMITER` on row 1 when the header has no commas but has semicolons |
| CSV not valid UTF-8 | 415 `UNSUPPORTED_FILE_TYPE` with code detail `BAD_ENCODING` and "save as CSV UTF-8" |
| CSV quoted fields with commas / new lines | Handled by Commons CSV (RFC 4180) |
| File name with a path or control characters | Path stripped, control characters removed, max 255 characters; shown escaped |
| More than 1,000 errors | The first 1,000 are returned, plus `totalErrors` and `truncated: true`; validation still runs to the end to count them (D-1) |
| Future month (after the current month in the company time zone) | 400 `VALIDATION_FAILED` on `month` with `FUTURE_MONTH` (D-6); past and current months are allowed |
| `month` not `YYYY-MM`, missing `siteId`/`templateId`/`file` | 400 `VALIDATION_FAILED` |
| Unknown template | 404 `NOT_FOUND` |
| A KPI column with no values in the whole file | That KPI gets no value for that month (no `kpi_value` row) |
| Replacing with a file that has fewer rows | Fine: the new version is complete on its own |
| The original file | Not stored in 1.0; rows are stored (ADR-004). Downloading the original is a 1.1 idea |
| Rejected uploads | Not audited (nothing changed) and not logged with contents; only the count of errors is logged |
| Superseded versions' rows | Kept, never updated (BR-01 "read-only"); they aren't used by KPIs or the dashboard |

## 3. Business rules

| Rule | Where it is enforced |
|---|---|
| **BR-01** one active upload | V6 partial unique index `ux_upload_active (site_id, template_id, period_month) where status = 'ACTIVE'` + unique `(site_id, template_id, period_month, version)`. `UploadService.accept()` supersedes the old active row and inserts the new one in the same transaction; the template row lock (F3 D-6) serialises concurrent uploads of the same template. |
| **BR-02** all-or-nothing, limits, formats | **Pass 1** (no DB): `FileTypeDetector` (magic bytes + extension: ZIP + `xl/workbook.xml` = xlsx, OLE2 = old/encrypted → 415, valid UTF-8 text = csv) → streaming parser → `RowValidator` collects all errors. **Pass 2** only if pass 1 is clean: the same file is read again and stored in one short transaction (D-2). 10 MB via the multipart limit (F2 D-5); 50,000 data rows counted while streaming. |
| **BR-03** header matching | `ingestion.domain.HeaderMatcher` using `datasets.domain.HeaderName.normalize()` (F3 D-7): each file header maps to exactly one template column in either language; missing / unknown / duplicate headers reported together; rows not checked if any header error (D-5). |
| **BR-04** fresh KPIs | `analytics.application.KpiService.recalculateUpload(uploadId, previousUploadId)` called by ingestion in the same transaction: deletes the previous upload's `kpi_value` rows and computes the new ones from the stored rows through the `UploadRows` port (D-3). The same code serves F3's `TemplateKpisChanged` listener (recalculate one KPI for all active uploads of a template). |
| **BR-05** site access | Before reading the file: role UPLOADER or ADMIN (`@PreAuthorize`), then `SiteAccess.canAccess(siteId)` (F1); unknown site ids look the same as unassigned ones for non-admins (403 `SITE_NOT_ASSIGNED`, no existence leak). Lists and history use the same filter in the query. |
| **BR-06** severity at upload | `analytics.domain.Severity.of(value, threshold)` (pure, D-8): no threshold → `OK`; `ABOVE`: value ≥ critical → CRITICAL, ≥ warning → WARNING; `BELOW` mirrored. Thresholds are empty until F7, so everything is `OK` until then. |
| **BR-07** months in the company time zone | `month` is a `YearMonth`; "current month" for D-6 = `YearMonth.now(clock.withZone(company zone))`. Stored as `date` on the 1st (V6 check). |
| **BR-08** inactive site | `SiteQueries.requireActive(siteId)` → 409 `SITE_INACTIVE` (F2). |
| **BR-09** audit | `UPLOAD_ACCEPTED` / `UPLOAD_REPLACED` in the same transaction; details: site, template, month, version, row count, file name, file size. Never cell values. |
| **BR-10** dates in the month | `RowValidator`: the template's single DATE column (F3 D-3) must have `YearMonth.from(date) == month` → `DATE_OUTSIDE_MONTH`. |
| **BR-11** lock on first upload | `TemplateLocks.lockForUpload(templateId)` (F3) at the start of pass 2's transaction; the template definition used for pass 1 is re-checked against the locked one (if columns changed in between, the upload is re-validated). |
| Template assigned to the site (F3 D-4) | `TemplateQueries.isAssigned(templateId, siteId)` → 409 `TEMPLATE_NOT_ASSIGNED`. |
| Memory (threat model: DoS) | Streaming only: POI `XSSFReader` + SAX with shared strings, never `XSSFWorkbook` on uploads; POI zip-bomb guard (`ZipSecureFile` minimum inflate ratio and max entry size) kept on; Commons CSV reads line by line; rows are inserted in JDBC batches of 1,000 (`reWriteBatchedInserts=true`). Proven by the 10 MB test with `-Xmx384m`. |
| Module boundaries | `ingestion` → `datasets`, `sites`, `identity`, `analytics`, `audit`. `analytics` → `datasets` only; it reads rows through its own `UploadRows` interface, implemented in `ingestion.infra` (dependency inversion, D-3). No cycle; Modulith verify test. |

### Check order for `POST /api/uploads`
1. Signed in, CSRF (F1) → 2. role UPLOADER/ADMIN → 3. form fields valid, month not in the future → 4. site access
(BR-05) → 5. site active (BR-08) → 6. template exists → 7. template assigned to site → 8. file size (multipart) →
9. file type → 10. pass 1: headers, then rows → 11. pass 2: lock, supersede, insert, KPIs, audit, commit → 201.

## 4. UX

### S-03 Upload (`/upload`, UPLOADER and ADMIN)
- **Pick:** site (assigned + active only), template (assigned to that site), month (month picker; default: last month
  in the company time zone; future months disabled). If only one site/template exists, it's pre-selected.
- **Replace warning:** when the chosen month already has an active upload, show "A file for this month exists
  (version 2, by Sara, 3 Nov 14:20). Uploading replaces it; the old version stays in history." before sending.
- **File:** drag-and-drop area + "Choose file" (`.xlsx`, `.csv`); client checks extension and 10 MB first. Link:
  "Download the empty template" (F3.2) in the UI language.
- **Progress (D-10):** a progress bar while the bytes upload, then "Checking the file…" until the answer arrives.
- **Success:** "Accepted: 3,000 rows, version 2 (replaced version 1)." Alerts from the result listed below (F7 styles them).
- **Errors (422):** "Nothing was saved. Fix these errors and upload again." Table: row, column, problem (translated from
  the code, using the template's min/max for `BELOW_MIN`/`ABOVE_MAX`), the bad value. Sort by row; filter by column.
  If truncated: "Showing the first 1,000 of 5,230 errors."
- **History:** for the chosen site/template/month, the versions (version, status, rows, uploader, time).
- States: idle · uploading (progress) · checking · success · rejected (error table) · error banner (403/409/413/415).
- PrimeVue: `Select`, `DatePicker` (month view), `FileUpload` (custom upload with progress), `DataTable` (virtual
  scroll for up to 1,000 errors), `ProgressBar`, `Message`, `Tag` (checked with the PrimeVue MCP in F4.5).

### RTL notes
- Row numbers, values and versions are wrapped in `dir="ltr"` inside Arabic sentences (bidi rule from Session 3B).
- Column names are shown in the language of the header the file used.

### Copy (en / ar)
| Key | English | العربية |
|---|---|---|
| `upload.title` | Upload a file | رفع ملف |
| `upload.site` / `upload.template` / `upload.month` | Site / Template / Month | الموقع / القالب / الشهر |
| `upload.drop` | Drop your .xlsx or .csv file here, or choose a file | أسقط ملف ‎.xlsx‎ أو ‎.csv‎ هنا، أو اختر ملفاً |
| `upload.checking` | Checking the file… | جارٍ فحص الملف… |
| `upload.accepted` | Accepted: {rows} rows, version {version}. | تم القبول: {rows} صفاً، الإصدار {version}. |
| `upload.replaceWarning` | A file for this month exists (version {version}, by {name}, {time}). Uploading replaces it; the old version stays in history. | يوجد ملف لهذا الشهر (الإصدار {version}، بواسطة {name}، {time}). الرفع سيستبدله ويبقى الإصدار القديم في السجل. |
| `upload.rejected` | Nothing was saved. Fix these errors and upload again. | لم يتم حفظ أي شيء. صحّح هذه الأخطاء وأعد الرفع. |
| `upload.truncated` | Showing the first {shown} of {total} errors. | عرض أول {shown} من {total} خطأ. |
| `rowErrors.NOT_A_NUMBER` | must be a number | يجب أن يكون رقماً |
| `rowErrors.NOT_A_DATE` | must be a date like 2026-10-31 | يجب أن يكون تاريخاً مثل 2026-10-31 |
| `rowErrors.REQUIRED` | is required | مطلوب |
| `rowErrors.BELOW_MIN` / `ABOVE_MAX` | must be at least {min} / at most {max} | يجب ألا يقل عن {min} / ألا يزيد عن {max} |
| `rowErrors.DATE_OUTSIDE_MONTH` | date must be inside {month} | يجب أن يكون التاريخ ضمن {month} |
| `rowErrors.HEADER_MISSING` / `HEADER_UNKNOWN` / `HEADER_DUPLICATE` | column is missing / column isn't in the template / column appears twice | العمود مفقود / العمود غير موجود في القالب / العمود مكرر |
| `rowErrors.TOO_MANY_ROWS` | the file has more than 50,000 rows | الملف يحتوي على أكثر من 50,000 صف |
| `rowErrors.WRONG_DELIMITER` | columns must be separated by commas (save as "CSV UTF-8") | يجب فصل الأعمدة بفواصل (احفظ بصيغة "CSV UTF-8") |
| `errors.SITE_INACTIVE` | This site is deactivated and can't receive uploads. | هذا الموقع غير نشط ولا يمكنه استقبال ملفات. |
| `errors.TEMPLATE_NOT_ASSIGNED` | This template isn't assigned to this site. | هذا القالب غير مخصص لهذا الموقع. |

## 5. API changes (update `api/openapi.yaml` first, then `pnpm -C frontend gen:api`)

Existing operations used: `POST /uploads`, `GET /uploads`, `GET /uploads/{uploadId}/history`.

| Change | Why |
|---|---|
| `POST /uploads`: add `400` (form fields, `FUTURE_MONTH`), `401`, `404` (template); `409` = `SITE_INACTIVE` or `TEMPLATE_NOT_ASSIGNED` | §3 check order |
| Row error item: `{ row, column, code, message, value }` (`value` = the cell text, max 50 characters; absent for header and file errors); 422 body adds `totalErrors` and `truncated` | D-1; users find the bad cell faster |
| Row error codes added: `NO_ROWS`, `HEADER_DUPLICATE`, `TEXT_TOO_LONG`, `WRONG_DELIMITER`; field code `FUTURE_MONTH` | §2 edge cases |
| `GET /uploads`: sort fields `uploadedAt` (default desc), `month`, `siteId`; `size` max 100 | Paging rules |
| `GET /uploads/{id}/history`: `404` for both "doesn't exist" and "not visible" (replace `403`), add `401` | api-conventions: 404 = missing or not visible (D-11) |
| `Upload`: add `fileSize` | Shown in history |
| `api-conventions.md`: new row/field codes; `TEMPLATE_NOT_ASSIGNED` (409); `BAD_ENCODING` moves from row codes to the 415 detail | Matches §2 |

### Role matrix (F4 endpoints)
| Endpoint | anonymous | VIEWER | UPLOADER | ADMIN |
|---|---|---|---|---|
| `POST /uploads` | 401 | 403 | assigned sites | all sites |
| `GET /uploads`, `GET /uploads/{id}/history` | 401 | assigned sites | assigned sites | all |

## 6. Data changes (Flyway; numbers after F2 D-2)

| File | Content | Task |
|---|---|---|
| `V6__uploads_and_rows.sql` | `upload` (FKs site, template, `uploaded_by` → `app_user`; `period_month date check (extract(day from period_month) = 1)`; `version int check (version >= 1)`; `status check in ('ACTIVE','SUPERSEDED')`; `file_name`, `file_size`, `row_count`, `uploaded_at`; unique `(site_id, template_id, period_month, version)`; partial unique `ux_upload_active`; index `(template_id, period_month)`); `data_row` (`upload_id` FK, `row_no`, `row_values jsonb not null`, PK `(upload_id, row_no)`) | F4.3a |
| `V7__kpi_values.sql` | `kpi_value` (FK `upload_id`; FK `kpi_id` → `kpi_definition` **on delete cascade** (F3 D-2); `site_id`, `period_month`, `value numeric not null`, **`part_a numeric not null`, `part_b numeric`** (the parts that roll up exactly across sites and months, F5 D-1: AVG = sum / count, PCT_OUTSIDE = outside / valued, SUM and COUNT = value / null, MIN and MAX = value / null), `severity check in (...)`; unique `(kpi_id, site_id, period_month)`; index `(kpi_id, period_month)`; partial index `ix_kpi_value_alerts (period_month) where severity <> 'OK'`) | F4.3a |

- `row_values` keys are the template's `column_key`s (ADR-004); numbers stored as JSON numbers, dates as `"yyyy-MM-dd"`,
  empty cells left out.
- KPI values are computed with `BigDecimal` and stored at scale 4 (`HALF_UP`); PCT_OUTSIDE is 0–100.
- JDBC URL gets `reWriteBatchedInserts=true` for fast batch inserts.

**Test fixtures** (`backend/src/test/resources/files/`): `climate-valid.xlsx`, `climate-row15-not-number.xlsx`,
`climate-wrong-headers-ar.xlsx`, `climate-date-outside-month.xlsx`, `climate-two-sheets.xlsx`, `sales-valid.csv`,
`sales-utf8-bom.csv`, `sales-semicolon.csv`, `sales-windows-1256.csv`, `old-format.xls`, `encrypted.xlsx`,
`fake.xlsx` (a PDF). `big-10mb.xlsx` and `too-many-rows.csv` are generated by a test helper (not committed).

## 7. Tasks (each ≤ 1 PR, < 400 lines; backlog IDs)

- [ ] **F4.1** Pure domain validators: `HeaderMatcher` (BR-03), `CellParser` (numbers incl. Arabic-Indic digits,
  dates, text), `RowValidator` (types, required, min/max, BR-10, text length), `ErrorCollector` (cap 1,000 + total).
  Unit tests only.
- [ ] **F4.2** Streaming parsers in `ingestion.infra`: `FileTypeDetector`, `XlsxRowReader` (POI SAX, first sheet,
  cached formula values, date cells), `CsvRowReader` (Commons CSV, UTF-8 ± BOM, encoding check, delimiter check),
  50,000-row stop. Fixture tests + **`memoryTest` Gradle task: 10 MB file, `-Xmx384m`, < 10 s** (NFR-02), run in CI.
- [ ] **F4.3a** (split of F4.3, D-9) V6 + V7 migrations; `analytics`: KPI accumulators (AVG…PCT_OUTSIDE) and
  `Severity` in `domain`, `KpiService.recalculateUpload` + `recalculateKpi` (F3's `TemplateKpisChanged` listener),
  `UploadRows` port. Unit tests for the math; integration tests on Testcontainers.
- [ ] **F4.3b** Upload use case: check order (§3), pass 1 / pass 2, supersede (BR-01), batch insert, KPI call,
  audit, `POST /api/uploads` (201 / 4xx / 422), `UploadRows` implementation. Integration + role-matrix tests.
- [ ] **F4.4** `GET /uploads` (paged, filters, BR-05) and `GET /uploads/{id}/history` (US-08).
- [ ] **F4.5** Frontend: S-03 (pickers, replace warning, drag-drop, progress, error table, history), AR/EN. Vitest.

Order: F4.1 → F4.2 → F4.3a → F4.3b → F4.4 → F4.5 (F4.1 and F4.2 can run in either order).

## 8. Test plan

| Level | Tests (names carry IDs) |
|---|---|
| **Unit (domain, no Spring)** | `BR03_headersMatchInEitherLanguageAnyCaseAnySpacing`, `BR03_missingUnknownDuplicateReportedTogether`, `US07_notANumberMessageHasRowAndColumn`, `US07_arabicIndicDigitsAccepted`, `US07_thousandsSeparatorRejected`, `US07_isoTextDateAndExcelDateAccepted`, `BR10_dateOutsideMonthRejected`, `US07_requiredEmptyRejected_optionalEmptyAllowed`, `US07_belowMinAboveMax`, `US07_textOver500Rejected`, `BR02_errorsCappedAt1000WithTotal`, KPI accumulators (`US09_avgMinMaxSumCountIgnoreEmpty`, `US04_pctOutsideUsesRowLimitAndValuedRowsOnly`, `US09_noValuesMeansNoKpi`), `BR06_severityAboveAndBelow`, `BR06_noThresholdIsOk`, `BR06_boundaryValuesAreInclusive` |
| **Parsers (fixtures)** | `BR02_xlsxFirstSheetOnly`, `BR02_xlsxFormulaUsesCachedValue`, `BR02_csvWithAndWithoutBom`, `BR02_csvWindows1256IsBadEncoding`, `BR02_semicolonCsvGivesWrongDelimiter`, `BR02_xlsIsUnsupported`, `BR02_encryptedXlsxIsUnsupported`, `BR02_pdfRenamedToXlsxIsUnsupported`, `BR02_stopsAt50001Rows`, `BR02_emptyRowsSkippedKeepingRowNumbers` |
| **Memory / speed** | `NFR02_tenMbXlsxValidatedUnder10sWith384mHeap` (separate `memoryTest` task, CI) |
| **Integration (Testcontainers PostgreSQL)** | `US06_validXlsxAccepted_kpisStored_audited`, `BR02_rejectsWholeFileWhenOneRowInvalid` (counts of upload/data_row/kpi_value unchanged, template still unlocked), `US08_reuploadSupersedesAndKeepsHistory`, `BR04_reuploadReplacesKpiValues`, `US08_rejectedReuploadKeepsOldVersionActive`, `BR01_concurrentUploadsSameMonthBothVersioned` (two threads), `BR01_partialIndexRejectsTwoActiveRowsBySql`, `BR11_firstUploadLocksTemplate`, `BR04_kpiChangeOnLockedTemplateRecalculatesStoredMonths` (F3 D-2), `BR09_auditHasNoCellValues`, `US08_historyNewestFirst`, `BR05_listAndHistoryFilteredBySite`, V6/V7 apply |
| **Security** | Role matrix rows for F4 (§5) incl. `BR05_uploadForUnassignedSiteIs403`, `BR05_unknownSiteLooksUnassigned`, `BR08_inactiveSiteIs409`, `TEMPLATE_NOT_ASSIGNED_is409`, `CSRF_missingOnUploadIs403` |
| **Frontend (Vitest)** | pickers show only assigned active sites and assigned templates (F1 Gherkin); future months disabled; replace warning shown when the month has an active upload; client rejects > 10 MB and `.xls`; error table shows translated messages with min/max; truncated banner; `dir="ltr"` on row numbers in Arabic |
| **E2E** | Phase 6 (H2): invalid upload → error list, nothing saved; valid upload → dashboard |
| **Manual (DoD)** | Upload valid, invalid and replacement files in the browser in Arabic and English |

## 9. Learning goals (easy mode)
- **Tech I'll learn:** streaming Excel with POI's SAX API (and why the normal API runs out of memory), zip bombs,
  detecting file types from magic bytes, UTF-8 vs Windows-1256, all-or-nothing transactions, partial unique indexes,
  JDBC batch inserts, row locks against races, dependency inversion between modules (a "port"), measuring memory
  with a small heap.
- **The part I'll write myself:** optional in P1. Good candidate: `CellParser` for numbers (Arabic-Indic digits) and
  its tests.

## 10. Decisions (all approved as recommended on 2026-12-18)

| ID | Question | Decision (approved, one-line reason) | Alternative not taken |
|---|---|---|---|
| **D-1** | "Every error" for a 50,000-row file could be 500,000 errors in one response. | **Return the first 1,000 plus `totalErrors` and `truncated`; keep counting to the end:** the user still learns the real size of the problem, the response stays small. | Return all errors (response of many MB; the browser table struggles) |
| **D-2** | How to keep it all-or-nothing without holding a large file in memory? | **Two passes over the uploaded temp file: pass 1 validates with no DB access, pass 2 stores in one short transaction:** invalid files never touch the DB, memory stays flat, locks are held briefly. Costs one extra parse (a few seconds at most, inside NFR-02). | One pass, inserting while validating inside a long transaction and rolling back on error (faster, but writes and locks for files that fail) |
| **D-3** | `ingestion` needs `analytics` (store KPIs, get alerts) and `analytics` needs the rows (recalculation) → a cycle. | **`ingestion` calls `analytics.KpiService` directly; `analytics` defines an `UploadRows` interface that `ingestion` implements; KPIs are always computed from stored rows:** no cycle, and one KPI code path for uploads and for F3's recalculation. | Compute KPIs while parsing inside `ingestion` (faster, but a second implementation for recalculation that could disagree) |
| **D-4** | Which number and date formats are accepted? | **Numbers with `.`, Arabic-Indic digits allowed, no thousands separators; dates as real Excel dates or `yyyy-MM-dd` text:** no guessing (anti-goal), and Arabic keyboards work. | Also accept `dd/MM/yyyy` (ambiguous with US `MM/dd`) |
| **D-5** | Must every template column appear in the file? | **Yes, every header present (any order, either language), no extras, no duplicates; rows aren't checked if headers are wrong:** the downloaded template always passes, and one header typo doesn't produce 50,000 row errors. | Allow missing optional columns and ignore extra ones (friendlier, but silently accepts a wrong file) |
| **D-6** | Which months can be uploaded? | **Any past month and the current month; future months refused (company time zone):** back-filling history is a real need; a future month is always a mistake. | Only the last 12 months (blocks the 24-month demo seed's real use) |
| **D-7** | Empty rows in the middle of the file? | **Skipped like trailing ones, keeping the file's row numbers:** an empty spacer row isn't data, and error row numbers still match Excel. | Treat them as rows (they'd fail every required column) |
| **D-8** | Severity (BR-06) is needed at upload time, but F7 comes later. | **Write the pure `Severity` rule and its tests in F4.3a; F7 adds the thresholds API and recalculation:** no thresholds exist before F7, so all values are `OK` until then. | Store `OK` now and compute severities for the first time in F7 |
| **D-9** | F4.3 (2 migrations + KPI math + use case + endpoint) is > 400 lines. | **Split into F4.3a (migrations + analytics) and F4.3b (upload use case + endpoint), same 7 h.** | One PR |
| **D-10** | NFR-02 says "with progress shown". | **Browser upload progress bar, then a "Checking the file…" state:** no server push needed; checking takes a few seconds at most. | Server-sent progress events during validation (more moving parts) |
| **D-11** | History of an upload the user can't see: 403 (contract) or 404? | **404, like a missing upload:** api-conventions already says 404 means "doesn't exist or isn't visible", so ids can't be probed. | Keep 403 |

No ADR needed: D-2 and D-3 apply ADR-001/ADR-004 rather than change them. If the `memoryTest` fails the
`-Xmx384m` budget, that result gets an ADR (hosting size or limits change).
