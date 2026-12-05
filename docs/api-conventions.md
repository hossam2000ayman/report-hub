# API conventions — P1 ReportHub

- **Date:** 2026-12-05 (Session 3) · Contract: `api/openapi.yaml` (source of truth)

## General
- Base path `/api`. JSON in and out, `camelCase` fields. Same origin as the SPA (ADR-002).
- Auth: session cookie (`SESSION`, HttpOnly, Secure, SameSite=Lax). Every `POST/PUT/DELETE` sends the CSRF token
  from the `XSRF-TOKEN` cookie in the `X-XSRF-TOKEN` header (ADR-003).
- Months: `YYYY-MM` strings (e.g. `2026-10`). Dates: ISO `YYYY-MM-DD`. Instants: ISO-8601 UTC (`2026-10-31T21:15:00Z`).
- Names that users see come in both languages (`nameEn`, `nameAr`); the SPA picks one. Error `title`/`detail`
  are English for logs; the SPA shows a translated message from the stable `code`.
- No `DELETE` endpoints in 1.0: things are **deactivated** (sites BR-08, users BR-14), never deleted.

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
| 403 | `PASSWORD_CHANGE_REQUIRED` | User with a temporary password calls anything except `PUT /api/me/password` |
| 404 | `NOT_FOUND` | Resource doesn't exist (or isn't visible to the user) |
| 409 | `DUPLICATE` | Unique value taken (site code, user email, KPI code) |
| 409 | `TEMPLATE_LOCKED` | Column change on a template that has uploads (BR-11) |
| 409 | `SITE_INACTIVE` | Upload for a deactivated site (BR-08) |
| 413 | `FILE_TOO_LARGE` | File > 10 MB (BR-02) |
| 415 | `UNSUPPORTED_FILE_TYPE` | Not `.xlsx`/`.csv` (BR-02) |
| 422 | `UPLOAD_VALIDATION_FAILED` | Any row/header error; `errors[]` has every error (BR-02, BR-03, BR-10) |
| 429 | `TOO_MANY_ATTEMPTS` | Login rate limit hit (threat model) |
| 500 | `INTERNAL_ERROR` | Unexpected; logged with the request ID |

### Row error codes (inside `errors[]` of `UPLOAD_VALIDATION_FAILED`)
`HEADER_MISSING` · `HEADER_UNKNOWN` · `REQUIRED` · `NOT_A_NUMBER` · `NOT_A_DATE` · `BELOW_MIN` · `ABOVE_MAX` ·
`DATE_OUTSIDE_MONTH` (BR-10) · `TOO_MANY_ROWS` (BR-02) · `BAD_ENCODING` (CSV not UTF-8)
