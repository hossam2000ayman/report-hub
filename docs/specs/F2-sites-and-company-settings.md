# Spec F2 — Sites & company settings

- **Release:** 1.0     **Status:** In review (2026-12-19; F2.1–F2.3 built, PRs open)
- **Traces to:** G-1, G-4 · US-03, US-17 · BR-05, BR-07, BR-08, BR-09 · NFR-03, NFR-04 · S-05, S-09
- **Sources:** business doc v0.2 §5 F2, data-model (V1 `site`, `company_settings`), api-conventions,
  `api/openapi.yaml` (company, sites), threat model (Tampering, Information disclosure, DoS rows), backlog F2.1–F2.3
- **Depends on:** F1.2 (role rules), F1.3 (`AuditService`, read-only `GET /sites`, F1 decision D-1)

## 1. Goal
An admin keeps the list of sites (bilingual name, code, city, active) and the company's names, logo and time zone,
so uploads, the dashboard and the PDF all use the right sites, the right month boundaries and the company's branding.

## 2. User stories & acceptance criteria

### Stories (from the business doc)
- **US-03** As an admin, I create/edit/deactivate sites (name AR/EN, code, city).
- **US-17** As an admin, I set company settings: name (AR/EN), logo (used in the PDF) and timezone (BR-07).

The business doc has no Gherkin for F2; everything below is added in this spec.

### Gherkin
```gherkin
Feature: Sites (US-03)

  Scenario: Admin creates a site
    When the admin creates site code "WH-14", name "Warehouse 14" / "مستودع 14", city "Giza"
    Then she gets 201 with the new site, active = true
    And an audit entry "SITE_CREATED" is written (D-6)

  Scenario: Code is not case-sensitive and is stored upper-case
    When the admin creates site code " wh-14 "
    Then the site is saved with code "WH-14"

  Scenario: Duplicate code, any case
    Given site "WH-03" exists
    When the admin creates a site with code "wh-03"
    Then 409 "DUPLICATE"

  Scenario: Admin edits a site
    Given site "WH-03" exists
    When the admin changes its English name to "Warehouse 03 (North)"
    Then the dashboard, upload page and PDF show the new name
    And "SITE_UPDATED" is audited with the old and new values

  Scenario: Deactivated site keeps its history but takes no uploads (BR-08)
    Given site "WH-07" has uploads for 2026-01 to 2026-10
    When the admin deactivates "WH-07"
    Then its past uploads and KPIs still show on the dashboard
    And it is no longer offered on the upload page
    And an upload for "WH-07" is refused with 409 "SITE_INACTIVE" (enforced in F4)

  Scenario: Reactivate a site
    Given "WH-07" is inactive
    When the admin sets it active again
    Then it can receive uploads again

  Scenario: Non-admins see only their assigned sites (BR-05)
    Given "sara" is an Uploader assigned to "WH-03" only
    When she calls GET /api/sites
    Then she gets exactly one site: "WH-03"

  Scenario Outline: Only admins change sites (deny by default)
    When <who> calls <endpoint>
    Then the answer is <status>
    Examples:
      | who       | endpoint            | status |
      | anonymous | GET /api/sites      | 401    |
      | VIEWER    | GET /api/sites      | 200    |
      | VIEWER    | POST /api/sites     | 403    |
      | UPLOADER  | PUT /api/sites/1    | 403    |
      | ADMIN     | POST /api/sites     | 201    |

Feature: Company settings (US-17)

  Scenario: Admin sets names and time zone
    When the admin saves name "Acme Facilities" / "أكمي للمرافق" and time zone "Asia/Riyadh"
    Then GET /api/company returns those values
    And "COMPANY_UPDATED" is audited with old and new values

  Scenario: Unknown time zone
    When the admin saves time zone "Mars/Olympus" (or "+02:00")
    Then 400 "VALIDATION_FAILED" with an error on "timezone"

  Scenario: Admin uploads a logo
    When the admin uploads a 200 KB PNG as the logo
    Then she gets 204, GET /api/company shows hasLogo = true
    And GET /api/company/logo returns the same image with Content-Type image/png

  Scenario: Logo is checked by its content, not its name
    When the admin uploads "logo.png" that is really an HTML or SVG file
    Then 415 "UNSUPPORTED_FILE_TYPE" and the old logo stays

  Scenario: Logo too big
    When the admin uploads a 1.5 MB JPEG
    Then 413 "FILE_TOO_LARGE" and the old logo stays

  Scenario: Every signed-in user can read the settings
    Given "sara" is a Viewer
    Then GET /api/company and GET /api/company/logo work for her
    And PUT /api/company and PUT /api/company/logo return 403 for her
```

### Other edge cases covered
| Case | Behaviour |
|---|---|
| Code with spaces / lower case | Trimmed and upper-cased before validation and save (D-1) |
| Code that doesn't match `^[A-Z0-9-]{2,20}$` after normalising | 400 `VALIDATION_FAILED` on `code` |
| Changing a site's code | Allowed if the new code is free; uploads point at the site id, so history is unaffected (D-1) |
| Names: blank or > 120 characters; city > 80 | 400 `VALIDATION_FAILED` on that field; names are trimmed |
| Same name as another site | Allowed (only the code is unique) |
| `PUT /api/sites/{id}` for a missing id | 404 `NOT_FOUND` |
| `siteId` not a number | 400 `VALIDATION_FAILED` |
| `GET /api/sites` with no `active` parameter | All visible sites, active and inactive (D-3); `?active=true` for pickers |
| Non-admin with no assigned sites | `GET /api/sites` → `[]` |
| Deactivating a site that users are assigned to | Assignments stay (viewers keep seeing its history); new user assignments to it are refused (F1 rule) |
| Deactivating an already inactive site | 200, no change; no audit entry when nothing changed |
| Two admins edit the same site at once | Last write wins (one admin per company in practice; no optimistic locking in 1.0) |
| Logo is a PNG/JPEG but its dimensions are huge (e.g. 20,000 × 20,000, a "decompression bomb") | 400 `VALIDATION_FAILED` on `file` with code `IMAGE_TOO_LARGE`; dimensions are read from the header without decoding the pixels (D-4) |
| Logo file is empty, missing, or a corrupt image | Missing part → 400 `VALIDATION_FAILED` on `file`; empty or unreadable → 415 `UNSUPPORTED_FILE_TYPE` |
| `GET /api/company/logo` when none was uploaded | 404 `NOT_FOUND`; the UI shows the company name instead |
| Removing the logo | Not in 1.0 (no `DELETE` endpoints, api-conventions); the admin can replace it |
| Time zone changed after uploads exist | Allowed; stored months don't move. It changes only future checks: BR-10 dates and the "month is complete" test in BR-13. The UI warns first (D-7) |
| Company names left at the V1 defaults | Valid; the settings page shows them so the admin can change them |

## 3. Business rules

| Rule | Where it is enforced |
|---|---|
| **BR-05** site visibility | `sites.application.SiteQueries.listVisible(SignedInUser, Boolean active)`: ADMIN → all; others → `where id in (:siteIds)` from the principal (`shared.security.SignedInUser`). Filter is in the query, never only in the UI. Role rules on every endpoint via `@PreAuthorize` (F1.2 deny-by-default). |
| **BR-07** company time zone | `company_settings.timezone`; validated as an IANA **region** id (`ZoneId.getAvailableZoneIds()` contains it; offsets like `+02:00` refused, D-7). `sites.application.CompanySettingsService.zone()` returns the `ZoneId` that F4 (BR-10) and F5 (BR-13) call. |
| **BR-08** deactivated sites | `site.active`. Rows are never deleted. `SiteQueries.requireActive(siteId)` throws `SITE_INACTIVE` (409); F4's upload use case calls it and owns the integration test. |
| **BR-09** audit (extended, D-6) | `AuditService.record(...)` in the same transaction: `SITE_CREATED`, `SITE_UPDATED` (changed fields old → new), `COMPANY_UPDATED`, `COMPANY_LOGO_UPDATED` (details: content type and size only, never the bytes). |
| Site code unique, case-insensitive | Domain `SiteCode` value (trim + upper-case + pattern) + V1 `unique` + new `check (code = upper(code))` in V4 (D-2). A unique violation becomes 409 `DUPLICATE`. |
| Logo is a real PNG/JPEG ≤ 1 MB (threat model: stored XSS via a fake image) | `sites.domain.LogoImage`: size ≤ 1,048,576 bytes; **magic bytes** decide the type (`89 50 4E 47` PNG, `FF D8 FF` JPEG), never the file name or the client's `Content-Type`; width and height ≤ 2000 read from the image header (D-4). V1 `check (logo_content_type in ('image/png','image/jpeg'))` stays as the last guard. |
| Logo served safely | `GET /api/company/logo` sends the **stored** content type, `X-Content-Type-Options: nosniff` (Spring Security default) and `Cache-Control: no-cache`. |
| Module boundaries (architecture rule) | `sites` owns `site` and `company_settings`; `identity` owns `user_site`. `identity` checks site ids through `sites.application.SiteQueries`, never the sites repository; `sites` reads the user's site ids from the `SignedInUser` principal. Modulith verify test (D-8). |

## 4. UX

### S-05 Sites (`/sites`, ADMIN only in the menu)
- Table: code, name (in the UI language), city, status tag (Active / Inactive). Sorted by code. Filter: "show inactive" toggle (off by default).
- "Create site" dialog: code, English name, Arabic name, city. Edit dialog: the same fields + "Active" switch.
- Turning "Active" off asks for confirmation: "Deactivated sites keep their history but can't receive uploads."
- States: loading skeleton · empty ("No sites yet. Create the first one.") · error banner from the `code` · data.
- PrimeVue: `DataTable`, `Dialog`, `InputText`, `ToggleSwitch`, `Tag`, `ConfirmDialog` (checked with the PrimeVue MCP in F2.3).

### S-09 Company settings (`/settings/company`, ADMIN only)
- Form: English name, Arabic name, time zone (searchable dropdown), Save.
- Time zone list from the browser (`Intl.supportedValuesOf('timeZone')`), the server validates (D-9). Changing it shows:
  "Months already uploaded don't move. New uploads and the missing-uploads list will use the new time zone."
- Logo: current logo preview (or "No logo"), "Upload logo" button. Client checks first (PNG/JPEG, ≤ 1 MB) for a fast
  message; the server checks again. After upload the preview reloads (cache-busting query string).
- States: loading · saving (button disabled) · saved toast · error banner.

### RTL notes
- Layout with logical properties (`margin-inline-start`, `text-align: start`).
- The **code** field and code column are always `dir="ltr"` (WH-03 must not flip).
- The **Arabic name** input is always `dir="rtl"`, the **English name** input always `dir="ltr"`, whatever the UI language.
- The time zone id (`Africa/Cairo`) is shown `dir="ltr"`.

### Copy (en / ar)
| Key | English | العربية |
|---|---|---|
| `sites.title` | Sites | المواقع |
| `sites.create` | Create site | إنشاء موقع |
| `sites.code` | Code | الرمز |
| `sites.nameEn` / `sites.nameAr` | English name / Arabic name | الاسم بالإنجليزية / الاسم بالعربية |
| `sites.city` | City | المدينة |
| `sites.active` / `sites.inactive` | Active / Inactive | نشط / غير نشط |
| `sites.showInactive` | Show inactive sites | عرض المواقع غير النشطة |
| `sites.deactivateConfirm` | Deactivated sites keep their history but can't receive uploads. | تحتفظ المواقع غير النشطة بسجلها لكن لا تستقبل ملفات جديدة. |
| `sites.empty` | No sites yet. Create the first one. | لا توجد مواقع بعد. أنشئ أول موقع. |
| `company.title` | Company settings | إعدادات الشركة |
| `company.timezone` | Time zone | المنطقة الزمنية |
| `company.timezoneWarning` | Months already uploaded don't move. New uploads and the missing-uploads list will use the new time zone. | الأشهر المرفوعة سابقاً لا تتغير. ستستخدم الملفات الجديدة وقائمة الملفات الناقصة المنطقة الزمنية الجديدة. |
| `company.logo` / `company.noLogo` | Logo / No logo | الشعار / لا يوجد شعار |
| `company.uploadLogo` | Upload logo (PNG or JPEG, max 1 MB) | رفع الشعار (PNG أو JPEG، حتى 1 ميغابايت) |
| `errors.DUPLICATE` (site) | This code is already used by another site. | هذا الرمز مستخدم لموقع آخر. |
| `errors.FILE_TOO_LARGE` | The file is too large. | الملف كبير جداً. |
| `errors.UNSUPPORTED_FILE_TYPE` | Only PNG or JPEG images are allowed. | يُسمح فقط بصور PNG أو JPEG. |
| `errors.IMAGE_TOO_LARGE` | The image is too large (max 2000 × 2000 pixels). | أبعاد الصورة كبيرة جداً (الحد 2000 × 2000 بكسل). |

## 5. API changes (update `api/openapi.yaml` first, then `pnpm -C frontend gen:api`)

Existing operations used: `GET/PUT /company`, `GET/PUT /company/logo`, `GET/POST /sites`, `PUT /sites/{siteId}`.

| Change | Why |
|---|---|
| `GET /sites`: describe `active` (omitted = all visible sites, D-3); list sorted by `code` | Pickers vs the admin table |
| `POST /sites`, `PUT /sites/{siteId}`: add `401`; `409` = `DUPLICATE` on code | No session; unique code |
| `SiteInput.code`: description "trimmed and upper-cased by the server before the pattern check" | D-1 |
| `PUT /company`: add `401` | No session |
| `GET /company/logo`: add `401`; document `Cache-Control: no-cache` | Signed-in only (D-4) |
| `PUT /company/logo`: add `400` (missing `file`, `IMAGE_TOO_LARGE`), `401`; `413` = `FILE_TOO_LARGE`, `415` = `UNSUPPORTED_FILE_TYPE` | Logo rules (§3) |
| `api-conventions.md`: field code `IMAGE_TOO_LARGE` for `file`; `FILE_TOO_LARGE` / `UNSUPPORTED_FILE_TYPE` also used by the logo (1 MB, PNG/JPEG) | Today they mention only BR-02 |

### Role matrix (F2 endpoints)
| Endpoint | anonymous | VIEWER | UPLOADER | ADMIN |
|---|---|---|---|---|
| `GET /sites` | 401 | assigned only | assigned only | all |
| `POST /sites`, `PUT /sites/{id}` | 401 | 403 | 403 | ✔ |
| `GET /company`, `GET /company/logo` | 401 | ✔ | ✔ | ✔ |
| `PUT /company`, `PUT /company/logo` | 401 | 403 | 403 | ✔ |

### Upload size settings (D-5)
`spring.servlet.multipart.max-file-size: 10MB`, `max-request-size: 11MB` set once here (F4 needs the same), the
1 MB logo limit checked in code. `MaxUploadSizeExceededException` → 413 `FILE_TOO_LARGE` in `GlobalExceptionHandler`.

## 6. Data changes (Flyway)

The tables already exist (V1). Only constraints are added.

| File | Content | Task |
|---|---|---|
| `V4__site_and_company_checks.sql` | `site`: `check (code = upper(code))`, `check (code ~ '^[A-Z0-9-]{2,20}$')`, `check (length(name_en) between 1 and 120)`, same for `name_ar`, `check (city is null or length(city) <= 80)`. `company_settings`: name length checks (1–120). | F2.1 (D-2) |

Because Flyway versions follow creation order, the later files move up by one: templates `V5`, uploads and rows `V6`,
KPI values `V7`. `docs/data-model.md` is updated in the same PR (D-2).

**Seed:** none new. F1's local seed already has 2 sites; the full demo seed (13 warehouses) is F5.2.

## 7. Tasks (each ≤ 1 PR, < 400 lines; backlog IDs)

- [ ] **F2.1** Sites API: `SiteCode` + `Site` domain, `SiteQueries` (`listVisible`, `requireActive`, `existActive(ids)`
  for identity), `SiteAdminService` (create / update / deactivate / reactivate), `DUPLICATE` mapping, audit entries,
  V4 migration, contract update. Builds on F1.3's read-only `GET /sites` (same `sites` module, D-8).
  Tests: BR05, BR08, duplicates, normalising, role matrix rows, V4 applies.
- [ ] **F2.2** Company settings API: `CompanySettingsService` (`get`, `update`, `zone()`), time zone validation,
  `LogoImage` (size, magic bytes, header dimensions), `GET/PUT /company/logo`, multipart limits + 413 mapping, audit.
  Tests: logo rules (unit), logo round-trip and fake-PNG rejection (integration), time zone rules.
- [ ] **F2.3** Frontend: S-05 sites table + dialogs + deactivate confirm; S-09 settings form + time zone select + logo
  upload with preview; menu items for ADMIN; AR/EN copy. Vitest for both pages.

Order: F2.1 → F2.2 → F2.3 (F2.2 can go before F2.1; F2.3 needs F1.4 app shell).

## 8. Test plan

| Level | Tests (names carry IDs) |
|---|---|
| **Unit (domain, no Spring)** | `US03_codeIsTrimmedAndUpperCased`, `US03_codeOutsidePatternRejected`, `US17_onlyRegionTimeZonesAccepted` (`Africa/Cairo` ok; `+02:00`, `UTC+2`, `Mars/Olympus` rejected), `US17_logoTypeComesFromMagicBytes`, `US17_logoOver1MbRejected`, `US17_logoDimensionsReadWithoutDecoding` (20,000 × 20,000 header → `IMAGE_TOO_LARGE`) |
| **Integration (Testcontainers PostgreSQL)** | `US03_adminCreatesSite_auditedSITE_CREATED`, `US03_duplicateCodeAnyCaseIs409`, `US03_updateSiteAuditsOldAndNew`, `US03_unknownSiteIs404`, `BR05_nonAdminSeesOnlyAssignedSites`, `BR05_activeFilter`, `BR08_deactivatedSiteKeepsRowsAndRequireActiveThrows`, `US17_companyUpdateRoundTrip`, `US17_logoRoundTripSameBytesAndType`, `US17_fakePngIs415_oldLogoKept`, `US17_logoOver1MbIs413`, `BR09_companyChangesAudited_noLogoBytesInDetails`, V4 applies and rejects a lower-case code inserted by SQL |
| **Security** | F2 rows added to the role-matrix parameterized test (§5); CSRF missing on `PUT /company/logo` → 403 |
| **Frontend (Vitest)** | sites table hides inactive by default; create dialog upper-cases code; deactivate asks for confirmation; `DUPLICATE` shows the translated message; settings form rejects a 2 MB file before upload; code column is `dir="ltr"` in Arabic |
| **E2E** | Not in F2 (Phase 6 flows) |
| **Manual (DoD)** | Create, edit, deactivate a site and change settings + logo in the browser in Arabic and English |

## 9. Learning goals (easy mode)
- **Tech I'll learn:** value objects that normalise input (`SiteCode`), mapping a DB unique violation to a clean 409,
  multipart uploads in Spring, why file type must come from magic bytes (and what a decompression bomb is),
  `ZoneId` and why offsets aren't time zones, module boundaries between `identity` and `sites`.
- **The part I'll write myself:** optional in P1. Good candidate: `SiteCode` and its unit tests (small and pure).

## 10. Decisions (all approved as recommended on 2026-12-18)

| ID | Question | Decision (approved, one-line reason) | Alternative not taken |
|---|---|---|---|
| **D-1** | How is the site code handled? | **Trim + upper-case on the server, unique, editable later:** same pattern as email; uploads use the site id, so a code change breaks nothing. | Make the code read-only after creation (one more rule and error, little gain) |
| **D-2** | Add DB checks for the site/company fields? V1 is already applied, so it needs a new migration. | **Yes, `V4__site_and_company_checks.sql`**, and later files move up by one (templates V5, uploads V6, KPIs V7): matches how `app_user` is protected in the DB. | App-only validation (no migration, but the DB accepts bad data from SQL or future bugs) |
| **D-3** | What does `GET /sites` return without `active`? | **All visible sites, active and inactive:** the dashboard must still show deactivated sites' history (BR-08); pickers send `active=true`. | Active only by default (easy to forget inactive sites in history views) |
| **D-4** | How strict is the logo check, and who can read it? | **Magic bytes + header dimensions ≤ 2000 × 2000, no re-encoding, signed-in users only:** blocks fake images and decompression bombs with the JDK alone. | Decode and re-encode every logo (strips metadata too, but more code and memory) |
| **D-5** | Where is the upload size limit set? | **Multipart max 10 MB globally now (F4 needs it), logo 1 MB in code, 413 mapping in the handler:** one place, set once. | Set 1 MB now and raise to 10 MB in F4 (two changes to the same setting) |
| **D-6** | BR-09 lists uploads, templates and users, not sites or settings. Audit them anyway? | **Yes:** `AuditService` already exists from F1.3, so it's a few lines, and "who renamed this site?" is a real question. | Follow BR-09 strictly and skip it |
| **D-7** | Allow changing the time zone after uploads exist? | **Allow, with a UI warning:** stored months don't move; only future BR-10/BR-13 checks change. Region ids only (`Africa/Cairo`), no fixed offsets (they ignore daylight saving). | Lock the time zone once any upload exists (safe but surprising if it was set wrong) |
| **D-8** | Which module owns sites? (F1.3 adds the read-only `GET /sites` first.) | **`sites` owns `site` + `company_settings`; F1.3 builds `GET /sites` there; `identity` checks site ids through `SiteQueries`:** matches the architecture's module list. | Put sites in `identity` (simpler for F1.3, but breaks the module plan) |
| **D-9** | Where does the time zone dropdown get its list? | **The browser's `Intl.supportedValuesOf('timeZone')`, validated by the server:** no extra endpoint. | A `GET /api/timezones` endpoint (exact server list, one more endpoint and test) |

No ADR needed: these refine the data model and API contract without changing an architecture choice.
D-2 changes the migration numbering in `docs/data-model.md`; that doc update goes in F2.1's PR.
