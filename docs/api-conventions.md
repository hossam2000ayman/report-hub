# API conventions — P1 ReportHub

- **Date:** 2026-12-05 (Session 3), updated 2026-12-18 (F1 spec) · Contract: `api/openapi.yaml` (source of truth)

## General
- Base path `/api`. JSON in and out, `camelCase` fields. Same origin as the SPA (ADR-002).
- Auth: session cookie (`SESSION`, HttpOnly, Secure, SameSite=Lax). Every `POST/PUT/DELETE` sends the CSRF token
  from the `XSRF-TOKEN` cookie in the `X-XSRF-TOKEN` header (ADR-003).
- CSRF bootstrap: the SPA calls `GET /api/me` on start. That answer (200 or 401) also sets the `XSRF-TOKEN` cookie,
  so the very first `POST` (sign-in) already has a token.
- Passwords: at most **72 bytes in UTF-8** (BCrypt limit; an Arabic character is 2 bytes). Longer → `VALIDATION_FAILED`,
  never silently cut.
- Months: `YYYY-MM` strings (e.g. `2026-10`). Dates: ISO `YYYY-MM-DD`. Instants: ISO-8601 UTC (`2026-10-31T21:15:00Z`).
- Names that users see come in both languages (`nameEn`, `nameAr`); the SPA picks one. Error `title`/`detail`
  are English for logs; the SPA shows a translated message from the stable `code`.
- Records with history are **deactivated** (sites BR-08, users BR-14), never deleted. Settings may be removed:
  `DELETE /api/thresholds/{kpiId}` is the only `DELETE` in 1.0 (spec F7 D-1).

## Lists, paging and sorting
- Small lists (sites, templates, thresholds) return a plain array.
- Growing lists (`/api/users`, `/api/uploads`) are paged: `?page=0&size=20&sort=uploadedAt,desc`
  (`size` max 100). Response: `{ "items": [...], "page": 0, "size": 20, "totalItems": 135 }`.

## Errors (RFC 9457 `application/problem+json`)
```json
{
  "type": "https://reporthub.dev/problems/upload-validation-failed",
  "title": "Upload validation failed",
  "status": 422,
  "code": "UPLOAD_VALIDATION_FAILED",
  "detail": "3 rows have errors. Nothing was saved.",
  "instance": "/api/uploads",
  "errors": [ { "row": 15, "column": "Temperature (°C)", "code": "NOT_A_NUMBER", "message": "must be a number" } ]
}
```
Never a stack trace. `errors[]` appears for validation problems only.

| HTTP | `code` | When |
|---|---|---|
| 400 | `VALIDATION_FAILED` | Request body/params invalid (Bean Validation); `errors[]` lists fields |
| 401 | `NOT_AUTHENTICATED` | No or expired session |
| 401 | `BAD_CREDENTIALS` | Wrong email/password, or user deactivated (same message on purpose) |
| 403 | `ACCESS_DENIED` | Role not allowed for this endpoint |
| 403 | `SITE_NOT_ASSIGNED` | User not assigned to the site (BR-05) |
| 403 | `CSRF_INVALID` | Missing or wrong CSRF token |
| 403 | `DEMO_RESTRICTED` | On the public demo only (NFR-06): changing a password, resetting one, editing a user, creating an admin |
| 403 | `PASSWORD_CHANGE_REQUIRED` | User with a temporary password calls anything except `GET /api/me`, `PUT /api/me/password` or `POST /api/auth/logout` |
| 404 | `NOT_FOUND` | Resource doesn't exist (or isn't visible to the user) |
| 409 | `DUPLICATE` | Unique value taken (site code, user email, KPI code) |
| 409 | `TEMPLATE_LOCKED` | Column change on a template that has uploads (BR-11) |
| 409 | `SITE_INACTIVE` | Upload for a deactivated site (BR-08) |
| 409 | `TEMPLATE_NOT_ASSIGNED` | Upload of a template that isn't assigned to the site (spec F3 D-4) |
| 409 | `SELF_CHANGE_NOT_ALLOWED` | Admin changes their own role or active flag, or resets their own password (no self-lockout) |
| 413 | `FILE_TOO_LARGE` | File > 10 MB (BR-02), or an xlsx that unpacks to too much (`reason: TOO_MUCH_DATA`), or company logo > 1 MB (F2) |
| 413 | `REQUEST_TOO_LARGE` | A request body other than an upload is over 1 MB (H1) |
| 415 | `UNSUPPORTED_FILE_TYPE` | Not a real `.xlsx`/`.csv` by its bytes and name (BR-02), with a `reason` (below); logo not a real PNG/JPEG by its bytes (F2) |
| 422 | `UPLOAD_VALIDATION_FAILED` | Any row/header error; `errors[]` has every error (BR-02, BR-03, BR-10) |
| 429 | `REPORT_IN_PROGRESS` | A report of this user is still being prepared, or two are running in the app (spec F6 D-2); `Retry-After: 5` |
| 429 | `TOO_MANY_ATTEMPTS` | 5 failed sign-ins for the same email + IP in 15 min; `Retry-After` header in seconds (threat model) |
| 500 | `INTERNAL_ERROR` | Unexpected; logged with the request ID |
| 503 | `SERVER_BUSY` | Too many files are being checked at once (memory budget); `Retry-After` in seconds |

### Field error codes (inside `errors[]` of `VALIDATION_FAILED`)
Bean Validation names (`NotBlank`, `Size`, …) for plain format problems, plus these business codes:
`PUT /api/me/password` → `currentPassword`: `WRONG_PASSWORD` · `newPassword`: `TOO_SHORT` (< 10 characters),
`TOO_LONG` (> 72 bytes in UTF-8), `SAME_AS_CURRENT`.
Users: `email` `INVALID_EMAIL`, `siteIds` `UNKNOWN_OR_INACTIVE_SITE`, `sort` `UNKNOWN_SORT`. Sites: `code`
`INVALID_CODE`, names `REQUIRED` / `TOO_LONG`. Company: `timezone` `UNKNOWN_TIME_ZONE`; logo `file` `IMAGE_TOO_LARGE`
(over 2000 × 2000 pixels).
Templates (paths like `columns[2].key`, `kpis[0].columnKey`): `REQUIRED`, `TOO_LONG`, `TOO_MANY` (> 50 columns or
> 20 KPIs), `INVALID_KEY`, `DUPLICATE_KEY`, `DUPLICATE_HEADER` (same header in either language, BR-03),
`FORMULA_PREFIX` (= + - @), `MIN_MAX_NUMBER_ONLY`, `MIN_GREATER_THAN_MAX`, `ONE_DATE_COLUMN`, `UNKNOWN_COLUMN`,
`NUMBER_COLUMN_REQUIRED`, `ROW_LIMIT_REQUIRED`, `ROW_LIMIT_NOT_ALLOWED`, `UNKNOWN_ID`, `UNKNOWN_OR_INACTIVE_SITE`.
`TEMPLATE_LOCKED` carries `errors[]` with code `LOCKED` for each locked field that changed (BR-11).

### Row error codes (inside `errors[]` of `UPLOAD_VALIDATION_FAILED`)
`HEADER_MISSING` · `HEADER_UNKNOWN` · `HEADER_DUPLICATE` · `REQUIRED` · `NOT_A_NUMBER` · `NOT_A_DATE` · `BELOW_MIN` ·
`ABOVE_MAX` · `DATE_OUTSIDE_MONTH` (BR-10) · `TEXT_TOO_LONG` (> 500 characters) · `EXTRA_VALUE` (a value in a column
with no header; `column` is the spreadsheet letter) · `TOO_MANY_ROWS` (BR-02) · `NO_ROWS` (only a header) ·
`WRONG_DELIMITER` (CSV separated by `;`)

Each item: `row` (the file's own row number, header = 1; absent for a whole-file problem such as `NO_ROWS`),
`column` (the header as the file wrote it), `code`, `message` (English), `value` (the bad cell, at most 50
characters; absent for header and file problems and empty cells). The 422 body adds `totalErrors` and `truncated`:
at most 1,000 items are returned, all are counted (spec F4 D-1).

A CSV that isn't valid UTF-8 is not a row problem: it is `415 UNSUPPORTED_FILE_TYPE` with `reason: BAD_ENCODING`
and the hint "save as CSV UTF-8".

### File reasons (`reason` on 415 / 413 of `POST /uploads`)
`WRONG_TYPE` (not a real .xlsx / .csv, or name and bytes disagree) · `OLD_OR_ENCRYPTED` (.xls or a password) ·
`STRICT_OOXML` · `DAMAGED` · `BAD_ENCODING` (CSV not UTF-8) · `TOO_MANY_COLUMNS` (values in more than 1,024 columns) ·
`TOO_MUCH_DATA` (413: the file unpacks to too much). `detail` holds an English hint; the SPA translates `reason`.

### Threshold field codes (400 `VALIDATION_FAILED`, spec F7)
`direction`: `REQUIRED`, `INVALID` · `warningValue`, `criticalValue`: `REQUIRED`, `INVALID` (more than 15 integer
digits) · `criticalValue`: `WRONG_ORDER` (ABOVE needs warning < critical, BELOW warning > critical; equal refused, D-2).

### Dashboard and report filter codes (400 `VALIDATION_FAILED`, spec F5 §2)
`templateId`: `REQUIRED` · `from`, `to`: `REQUIRED`, `INVALID` (not `YYYY-MM`) · `from`: `FROM_AFTER_TO` · `to`:
`PERIOD_TOO_LONG` (more than 36 months, D-3), `FUTURE_MONTH` (after the current month in the company time zone) ·
`siteIds`: `TOO_MANY` (more than 1,000), `UNKNOWN_ID` (admin only; a non-admin asking for a site that isn't theirs,
or an unknown one, gets 403 `SITE_NOT_ASSIGNED`, so ids can't be probed).

### Upload form field codes (400 `VALIDATION_FAILED`)
`siteId`, `templateId`: `REQUIRED`, `INVALID` · `month`: `REQUIRED`, `INVALID` (not `YYYY-MM`), `FUTURE_MONTH`
(after the current month in the company time zone, spec F4 D-6) · `file`: `REQUIRED`.
