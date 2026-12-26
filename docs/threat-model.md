# Threat model (STRIDE-light) — P1 ReportHub

- **Date:** 2026-12-05 (Session 2) · re-check in Phase 6 with `/security-review`
- **Scope:** Release 1.0. One company per deployment; production and a public demo on one PC (ADR-010, ADR-011).

## What we protect
| Asset | Why it matters |
|---|---|
| User accounts and sessions | Control who can upload and see data |
| Uploaded rows and KPIs | Managers decide on these numbers; wrong data = wrong decisions |
| Site access rules (BR-05) | An uploader must not touch other sites' data |
| Audit log (BR-09) | Proves who changed what |
| Server memory and CPU | ~512 MB container; one huge file could take the demo down |

## Trust boundaries
1. **Browser → Spring Boot app** (internet, HTTPS). Everything the browser sends is untrusted, including uploaded files.
2. **App → PostgreSQL** (same PC, private Compose network, no published port; a remote database would need TLS with the certificate checked: `sslmode=verify-full`).
3. **PDF output → reader's PDF viewer / Excel template → user's Excel.**

## Threats (STRIDE) and mitigations
| STRIDE | Threat | Mitigation | Where |
|---|---|---|---|
| **S**poofing | Password guessing on `/api/auth/login` | BCrypt; rate-limit failed logins per IP + email (5 in 15 min → 429 for 15 min); client IP from Tomcat's RemoteIpValve (`forwarded.strategy: web-server`: rightmost untrusted `X-Forwarded-For` entry, so a client can't spoof it; check at deploy with the admin-only `GET /api/diagnostics/client-address` from two networks (D1; the proxy chain in front of the app must be checked), and narrow the trusted proxies to the real hops with `SERVER_TOMCAT_REMOTEIP_INTERNALPROXIES`, since Tomcat's default trusts every private range; runbook, first deploy step 5); over-long passwords rejected before counting, and blocks kept apart from the failure counters so a flood of other pairs can't end a block early; an IP holding 20 active blocks gets no new pairs (credential stuffing), except pairs that signed in successfully from it in the last 30 days (shared office IPs); later hardening (H1): CAPTCHA/progressive delay and a shared store if the app ever runs as several instances; generic "invalid credentials" message | F1, Phase 6, D1 |
| **S**poofing | Session hijack | HttpOnly + Secure + SameSite=Lax cookie; new session ID on login; 8 h timeout; sessions in DB so logout/deactivation is instant (BR-14) | ADR-003 |
| **T**ampering | CSRF: another site triggers an upload with the user's cookie | Spring CSRF token required on every POST/PUT/DELETE | ADR-003 |
| **T**ampering | SQL injection via filters or JSONB keys | Bind parameters only (JPA/JdbcClient); column names come from the template, never from the request | F4, F5 |
| **T**ampering | Uploader changes another site's data by editing `siteId` | Server checks role + site assignment on every endpoint (BR-05); tests for each role | All features |
| **R**epudiation | "I didn't replace that file" | Audit log: who, what, when for upload, replace, template and user changes (BR-09); old versions kept (BR-01) | F4, audit |
| **I**nformation disclosure | Viewer sees unassigned sites via the dashboard or PDF API | Same site filter applied in the query, not only in the UI (BR-05) | F5, F6 |
| **I**nformation disclosure | Secrets or personal data in logs or git | Env vars + hosting secrets; `.gitignore`; never log passwords, tokens, file contents (CLAUDE.md) | All |
| **I**nformation disclosure | Stack traces in error responses | problem+json with stable `code`, no stack traces in prod | shared |
| **D**enial of service | 10 MB "zip bomb" `.xlsx` or 1M-row file exhausts memory | 10 MB / 50,000-row limits (BR-02) checked while streaming; POI streaming API; POI zip-bomb protection kept on; upload size limit in Spring config | F4 |
| **D**enial of service | Many PDF requests block the app | One PDF at a time per user and two in the app (429 `REPORT_IN_PROGRESS`, in memory: one container); bounded content (≤ 36 months, ≤ 1,000 outliers); measured: biggest demo report 10–15 pages, ~3 s, ~105 MB of a 384 MB heap | F6 |
| **D**enial of service | An xlsx part POI parses whole (`[Content_Types].xml`, `.rels`, workbook, properties) that barely compresses exhausts memory before any streaming cap (H1, found by the automated review) | `ZipPrecheck`: ≤ 1,000 parts; every part ≤ 1 MB and ≤ 4 MB together, except those whose declared content type is streamed (sheet, shared texts, styles) or an image; ambiguous names refused; POI opens only a clean copy of the checked entries (no zip-reader differential) | F4, H1 |
| **D**enial of service | A huge JSON body (also on the public sign-in) is read whole by Jackson (H1) | Every non-multipart body ≤ 1 MB, by `Content-Length` and while reading a chunked body: 413 `REQUEST_TOO_LARGE` | H1 |
| **I**nformation disclosure / SSRF | Report content makes the server fetch a URL or read a file while rendering the PDF | The renderer's resource gate allows only inline `data:image/png|jpeg` (the logo); fonts are bundled; charts are generated SVG with text as outlines | F6 |
| **E**levation of privilege | Uploader calls admin endpoints directly | `@PreAuthorize` role checks on server; deny by default; tests per role | F1 + all |
| **T**ampering (output) | **Formula injection**: a cell like `=HYPERLINK(...)` in exported Excel runs in the admin's Excel | Text values starting with `= + - @` are stored as text and escaped in any Excel export | F3, F4 |
| **T**ampering (output) | HTML/script in a value appears in the PDF or dashboard | Vue escapes by default (no `v-html`); Thymeleaf escapes by default (`th:text`, never `th:utext`) | F5, F6 |

## Demo-specific rules (NFR-06), built in H3
- The public password (`DEMO_PASSWORD`, shown on the sign-in page) opens only the demo **uploader** and **viewer**.
  The demo admin has its own secret (`DEMO_ADMIN_PASSWORD`, never shown; empty = a random password nobody knows),
  so visitors of the public demo are never admins (security review H3).
- `DemoAccountPolicy` (demo profile only), asked by the identity services with the bound values: no password change
  or reset, no user edits, no new admins (403 `DEMO_RESTRICTED`). It replaced a URL/body filter that the security
  review showed could be skipped by another spelling of the path or the JSON (H3).
- At every start-up the demo admin's password is made to match the configuration (`DEMO_ADMIN_PASSWORD`, or a fresh
  random one) and, if it changed, its sessions end after commit; start-up refuses `DEMO_ADMIN_PASSWORD == DEMO_PASSWORD`.
  Rotate `DEMO_PASSWORD` when this is first deployed.
- **Deployment (D1, ADR-010):** production runs on one PC with Docker Compose, published by Tailscale Funnel
  (HTTPS). Secrets (`DB_PASSWORD`, `ADMIN_INITIAL_PASSWORD`) exist only in the git-ignored `infra/.env.prod`;
  the initial admin password must be changed at first sign-in and is then removed. PostgreSQL has no published
  port and the app listens on `127.0.0.1` only, so Funnel is the one way in. A remote database is reached
  only with the certificate and host name checked (`sslmode=verify-full`; `DatabaseTlsGuard` stops the
  start-up in `prod`/`demo` if a remote URL asks for less). The public health URL (liveness) reveals only
  `UP`. Backups are a manual `pg_dump` (runbook), which is a recovery risk until a managed host is used.
  Steps: `docs/runbook.md`.
- **Demo beside production (ADR-011):** both apps share one host name (ports 443 and 8443), and neither cookies nor
  `SameSite` separate ports. So the session cookies have different names (`DEMO_SESSION`, `SESSION`), and a session
  id of one app means nothing in the other: separate databases, passwords and containers. The `XSRF-TOKEN` cookie
  is shared, which is harmless: it only has to equal the header sent with it. Each app is limited to 1 GB of memory,
  so a flood on the demo can't take production's memory.
- `DemoReset` (demo profile only, never local or prod): every night at 03:00 Cairo, all data is wiped and re-seeded;
  sessions go too, so everyone is signed out. Audited as `DEMO_RESET`. Also at start-up when the data is more than a day
  old, for a host that sleeps through the night (ADR-012).
- **Hosted demo (ADR-012, SnapDeploy + Neon):** only demo data leaves the PC. The host pulls a public image and gets no
  GitHub access; the image holds no secrets. The Neon password exists only in the host's settings, and the database is
  reached with `sslmode=verify-full`. `DEMO_ADMIN_PASSWORD` is set only while checking the client address, then
  removed (the next start gives the admin a random password). **Open:** that check hasn't been done yet. If the host hides
  visitors' addresses, wrong passwords from one visitor could lock a demo account for everyone for 15 minutes; no data
  is at risk.
- No real emails: the app has no mail library or mail code at all in 1.0.

## Top 3 risks to test first
1. Site access (BR-05) on every endpoint → role-by-role integration tests.
2. Upload limits and memory (DoS) → `memoryTest` (F4.2): a 9.4 MB, 50,000-row xlsx read and validated twice with `-Xmx384m` in ~5 s; runs in CI as part of `check`.
   Limits in `PoiSpreadsheetReader`: zip entries ≤ 128 MB unpacked (a 9.4 MB workbook has a 46 MB sheet) and ≥ 1 % packed/unpacked ratio (`ZipSecureFile`), at most 500,000 shared texts / 10 M characters, cells ≤ 32,767 characters, values in ≤ 1,024 columns, ≤ 1,048,576 rows read, XML tags ≤ 64 KB (SAX buffers whole tags), CSV fields counted before Commons CSV builds a record; xlsx read by small SAX handlers with POI's hardened XML parser (no DTDs, no external entities), never `XSSFWorkbook`; CSV decoded as strict UTF-8.
3. CSRF + session settings → checked in F1 with a test that a POST without the token fails.
