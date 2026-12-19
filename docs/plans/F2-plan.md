# Plan F2: sites and company settings

- **Date:** 2026-12-19 · **Status:** Autopilot (plans by Claude, reviewed with the feature)
- **Spec:** `docs/specs/F2-sites-and-company-settings.md` (Approved, D-1…D-9) · **Backlog:** F2.1–F2.3 (12 h)
- **Branches:** `feat/F2.1-sites-api` (from the F1 stack + specs branch), then F2.2, F2.3 stacked
- **Production rules:** DB constraints behind every rule, one transaction per change with its audit entry,
  bounded inputs, no file bytes in logs or audit details, ADMIN-only writes checked on the server.

## F2.1 — sites API

| File | Change |
|---|---|
| `db/migration/V4__site_and_company_checks.sql` | `site`: `code = upper(code)`, code pattern `^[A-Z0-9-]{2,20}$`, name lengths 1–120, city ≤ 80; `company_settings`: name lengths 1–120 (D-2) |
| `docs/data-model.md` | Migration plan renumbered: V4 checks, V5 templates, V6 uploads + rows, V7 KPI values (D-2) |
| `sites/domain/SiteCode.java` | Value object: trim + upper-case, pattern check (D-1) |
| `sites/domain/SiteDraft.java` | Validated input (code, names trimmed 1–120, city ≤ 80 or null) returning every problem with its field |
| `sites/domain/SiteRepository.java` (+ JDBC) | `findById`, `insert`, `update`; unique violation surfaces as `DataIntegrityViolationException` |
| `sites/application/SiteAdminService.java` | `create`, `update` (also activate/deactivate, BR-08) in one transaction; `DUPLICATE` (pre-check + constraint race); audit `SITE_CREATED`, `SITE_UPDATED` (changed fields only; nothing when unchanged, D-6) |
| `sites/application/SiteQueries.java` | `requireActive(siteId)` → 409 `SITE_INACTIVE` (BR-08; F4 calls it) |
| `sites/api/SiteController.java` | `POST /api/sites` (201 + Location), `PUT /api/sites/{id}`; `@PreAuthorize(ADMIN_ONLY)` |
| `api/openapi.yaml`, `frontend/src/api/schema.d.ts` | 401 on writes; 409 = `DUPLICATE`; code normalisation described |

Tests: `SiteCodeTest`, `SiteDraftTest` (unit); `SitesAdminTests` (create + audit, normalised code, duplicate any
case, update diff audit, no-op, 404, deactivate keeps history, reactivate, `requireActive`, validation 400s, V4
check by SQL); role-matrix rows.

## F2.2 — company settings + logo

| File | Change |
|---|---|
| `sites/domain/CompanyTimeZone.java` | Only IANA region ids (`Area/City` in `ZoneId.getAvailableZoneIds()`), no offsets (D-7) |
| `sites/domain/LogoImage.java` | ≤ 1 MiB; type from magic bytes (PNG `89 50 4E 47 0D 0A 1A 0A`, JPEG `FF D8 FF`); width/height ≤ 2000 read from the header with an `ImageReader` without decoding pixels (D-4) |
| `sites/application/CompanySettingsService.java` | `get`, `update`, `uploadLogo`, `logo`, `zone()` (BR-07, used by F4/F5); audit `COMPANY_UPDATED`, `COMPANY_LOGO_UPDATED` (type + size only) |
| `sites/api/CompanyController.java` | `GET/PUT /api/company`, `GET/PUT /api/company/logo` (multipart); stored content type, `Cache-Control: no-cache`, `nosniff` |
| `application.yml`, `GlobalExceptionHandler` | multipart 10 MB / 11 MB (D-5); `MaxUploadSizeExceededException` → 413 `FILE_TOO_LARGE` |
| `api/openapi.yaml`, conventions | 400/401/413/415 on logo; `IMAGE_TOO_LARGE` field code |

Tests: time zone + logo unit tests (fake PNG, 20,000 × 20,000 header, > 1 MiB, JPEG), `CompanySettingsTests`
(round trips, 415 keeps old logo, 413, audit without bytes, viewer read-only), role-matrix rows.

## F2.3 — frontend S-05 sites, S-09 company settings
`SitesView` (table, show-inactive toggle, create/edit dialog, deactivate confirm), `CompanySettingsView` (names, time
zone select from `Intl.supportedValuesOf('timeZone')` with change warning, logo preview + upload with client checks),
admin menu items, AR/EN copy, `dir="ltr"` on codes and zone ids. Vitest for both pages.
