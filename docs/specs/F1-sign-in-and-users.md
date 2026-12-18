# Spec F1 — Sign in & users

- **Release:** 1.0     **Status:** Approved (2026-12-18)
- **Traces to:** G-4 · US-01, US-02, US-16 · BR-05, BR-09, BR-14 · NFR-03, NFR-04, NFR-06 · S-01, S-06 · ADR-003
- **Sources:** business doc v0.2 §5 F1, data-model (V1–V3), api-conventions, `api/openapi.yaml` (auth, users),
  threat model (Spoofing, CSRF, Elevation rows), backlog F1.1–F1.5

## 1. Goal
People sign in with email and password, stay signed in for the working day, see only what their role allows,
and an admin manages users (create, change role and sites, reset password, deactivate) with every change audited.

## 2. User stories & acceptance criteria

### Stories (from the business doc)
- **US-01** As an admin, I create a user with a temporary password and assign a role (Admin, Uploader, Viewer) and the sites they can access.
- **US-02** As a user, I sign in with email + password and stay signed in for the working day (session ends after 8 hours).
- **US-16** As an admin, I change a user's role and sites, reset their password, or deactivate them; deactivated users can't sign in.

### Gherkin (business doc)
```gherkin
Scenario: Uploader only sees assigned sites
  Given user "sara" is an Uploader assigned to site "Warehouse 03"
  When she opens the upload page
  Then she can only choose "Warehouse 03"
```
F1 delivers the data behind this (`GET /api/me` → `siteIds`). The upload page itself is F4 and re-tests it.

### Gherkin added in this spec
```gherkin
Feature: Sign in (US-02)

  Scenario: Successful sign-in
    Given an active user "sara@acme.test" with password "correct-horse-1"
    When she signs in with that email and password
    Then she gets 200 with her role and site ids
    And a new session cookie is set (HttpOnly, SameSite=Lax; Secure in prod)

  Scenario: Email is not case-sensitive
    When "Sara@ACME.test " signs in with the right password
    Then sign-in succeeds

  Scenario Outline: Same error for every sign-in failure (no account guessing)
    When I sign in with <case>
    Then I get 401 with code "BAD_CREDENTIALS" and the same message
    Examples:
      | case                         |
      | a wrong password             |
      | an email that doesn't exist  |
      | a deactivated user (BR-14)   |

  Scenario: Too many failed attempts
    Given 5 failed sign-ins for "sara@acme.test" from the same IP in 15 minutes
    When she tries again, even with the right password
    Then she gets 429 "TOO_MANY_ATTEMPTS" with a Retry-After header

  Scenario: Session lasts the working day, then ends
    Given sara signed in at 08:00
    Then her requests at 15:59 succeed
    And her requests at 16:01 get 401 "NOT_AUTHENTICATED"

  Scenario: Session survives an app restart (ADR-003)
    Given sara is signed in
    When the app restarts (free-tier sleep or deploy)
    Then her next request still succeeds

  Scenario: Change request without CSRF token
    Given sara is signed in
    When she sends POST /api/auth/logout without the X-XSRF-TOKEN header
    Then she gets 403 "CSRF_INVALID"

  Scenario: Sign out
    When sara signs out
    Then her session is deleted and GET /api/me returns 401

Feature: Temporary password

  Scenario: Must change the temporary password first
    Given the admin created "omar" with a temporary password
    When omar signs in
    Then GET /api/me shows mustChangePassword = true
    And any other API call returns 403 "PASSWORD_CHANGE_REQUIRED"
    When he changes his password with the right current password
    Then mustChangePassword becomes false and the other API calls work

  Scenario: Wrong current password
    When omar changes his password with a wrong current password
    Then he gets 400 "VALIDATION_FAILED" with an error on "currentPassword"

Feature: User administration (US-01, US-16)

  Scenario: Admin creates a user
    When the admin creates "omar@acme.test", role Uploader, sites [Warehouse 03], temporary password
    Then the user exists, must change password, and an audit entry "USER_CREATED" is written (BR-09)
    And the response and the audit entry never contain the password

  Scenario: Duplicate email, any case
    Given "omar@acme.test" exists
    When the admin creates "OMAR@acme.test"
    Then 409 "DUPLICATE"

  Scenario: Deactivate signs the user out now (BR-14)
    Given omar is signed in
    When the admin deactivates omar
    Then omar's next request gets 401 and he can't sign in again
    And his past audit entries stay

  Scenario: Role or site change takes effect now
    Given omar (Uploader, Warehouse 03) is signed in
    When the admin changes his sites to [Warehouse 05]
    Then omar's sessions end and after signing in again he sees only Warehouse 05

  Scenario: Admin resets a password
    When the admin resets omar's password
    Then omar's sessions end, he must change the password at next sign-in, and "USER_PASSWORD_RESET" is audited

  Scenario: Admin can't lock the company out
    When an admin changes their own role or deactivates themselves
    Then 409 "SELF_CHANGE_NOT_ALLOWED"

  Scenario Outline: Only admins manage users (deny by default)
    When <who> calls <endpoint>
    Then the answer is <status>
    Examples:
      | who       | endpoint                 | status |
      | anonymous | GET /api/users           | 401    |
      | VIEWER    | GET /api/users           | 403    |
      | UPLOADER  | POST /api/users          | 403    |
      | ADMIN     | GET /api/users           | 200    |
```

### Other edge cases covered
| Case | Behaviour |
|---|---|
| Email with spaces / upper case | Trimmed and lower-cased before save and before sign-in |
| ADMIN with `siteIds` in the request | Ignored and stored empty (admins see all, BR-05) |
| UPLOADER/VIEWER with an unknown or inactive site id | 400 `VALIDATION_FAILED` on `siteIds` |
| UPLOADER/VIEWER with no sites | Allowed (sees nothing until assigned); UI shows a warning |
| New password equal to the current one | 400 `VALIDATION_FAILED` on `newPassword` |
| Password longer than 72 bytes (BCrypt limit) | 400 `VALIDATION_FAILED` (see decision D-3) |
| `PUT /api/users/{id}` for a missing id | 404 `NOT_FOUND` |
| Unknown sort field on `GET /api/users` | 400 `VALIDATION_FAILED` |
| `size` > 100 | 400 `VALIDATION_FAILED` |
| Sign out without a session | 204 (idempotent) |
| Own password change | Other sessions of that user end, the current one stays |
| Empty database in production | First admin created from env vars at startup (decision D-2) |

## 3. Business rules

| Rule | Where it is enforced |
|---|---|
| **BR-05** role + site access | F1 builds the base: deny-by-default `SecurityFilterChain`, `@PreAuthorize` per endpoint, the principal carries `role` and `siteIds`. A `SiteAccess` helper in `identity.application` (`canAccess(siteId)`) is what F2–F6 call. Tested by the role matrix (§8). |
| **BR-09** audit user changes | `audit` module: `AuditService.record(actor, action, entityType, entityId, details)` called from the users use cases in the **same transaction**. Actions: `USER_CREATED`, `USER_UPDATED` (old → new role/sites/active/name), `USER_PASSWORD_RESET`. `details` never holds passwords or hashes. |
| **BR-14** deactivated users | Sign-in: inactive user → `BAD_CREDENTIALS` (same as a wrong password). Deactivation deletes all their sessions through Spring Session's `FindByIndexNameSessionRepository` (instant, ADR-003). Rows are never deleted. |
| NFR-04 password hashing | `BCryptPasswordEncoder` (strength 10, Spring default) in `identity.infra`; plain passwords never logged, never stored, never returned. |
| US-02 8-hour session | Absolute limit: login time saved in the session; a small filter ends sessions older than 8 h. Spring Session idle timeout also 8 h so old rows get cleaned (decision D-4). |
| Session fixation | New session id on sign-in (`changeSessionId`), via Spring Security's session strategy. |
| Temporary password | `app_user.must_change_password`; a filter returns 403 `PASSWORD_CHANGE_REQUIRED` for every `/api` call except `GET /api/me`, `PUT /api/me/password`, `POST /api/auth/logout` and `POST /api/auth/login` (signing in again; added in F1.2). |
| Login rate limit (threat model) | In-memory counter per (email, client IP): 5 failures in 15 min → 429 for 15 min. Client IP from Tomcat's RemoteIpValve via `server.request.header.forwarded.strategy: web-server` (plan F1.2 P-10): it trusts only private-network proxies and uses the rightmost `X-Forwarded-For` entry they didn't add, which a client can't fake (`framework` would use the first entry, which the client writes). To check at deploy (D1): Render's proxy connects from a private address. Resets on restart (acceptable for 1.0). No new dependency. |
| No self-lockout (new) | `UserAdminService`: an admin can't change their own `role` or `active` → 409 `SELF_CHANGE_NOT_ALLOWED`. Because nobody can demote themselves, the last admin can never be removed. |
| Email unique, case-insensitive | Lower-cased in the domain + `unique` + `check (email = lower(email))` in V1. |

## 4. UX

### S-01 Sign in (`/sign-in`)
- Email, password, "Sign in" button, language switch (top end corner). Enter submits.
- States: idle · submitting (button disabled + spinner) · error banner from the `code` · 429 shows the wait time.
- After sign-in: go to the page the user originally asked for (`?redirect=`), else `/`. If `mustChangePassword` → `/change-password`.

### Change password (`/change-password`)
- Current password, new password, repeat new password; client-side check: ≥ 10 characters and both match.
- Shown alone (no app menu) while the change is required.

### App shell (all signed-in pages)
- Top bar: app name, user's display name, role, language switch, "Sign out". Menu items by role
  (Users only for ADMIN). Layout uses logical properties; in Arabic the menu sits on the right.
- Route guards: no session → `/sign-in?redirect=…`; wrong role → home with a "no access" message.
  The server still checks every call (the guard is only for comfort).
- Any API 401 → back to sign-in; any 403 `PASSWORD_CHANGE_REQUIRED` → `/change-password`.

### S-06 Users (`/users`, ADMIN only)
- Paged table: name, email, role, sites (count + names), active, created. Sort by name / email / created.
- "Create user" dialog: email, display name, role, sites (multi-select, hidden for ADMIN), temporary password
  with a "generate" button (copy it now; it is never shown again).
- Edit dialog: name, role, sites, active toggle; own role/active disabled with a hint.
- "Reset password" action with confirm; shows the new temporary password once.
- States: loading skeleton · empty ("No users yet") · error banner · data.

### Copy (en / ar)
| Key | English | العربية |
|---|---|---|
| `auth.signIn` | Sign in | تسجيل الدخول |
| `auth.email` | Email | البريد الإلكتروني |
| `auth.password` | Password | كلمة المرور |
| `auth.signOut` | Sign out | تسجيل الخروج |
| `errors.BAD_CREDENTIALS` | Email or password is incorrect. | البريد الإلكتروني أو كلمة المرور غير صحيحة. |
| `errors.TOO_MANY_ATTEMPTS` | Too many attempts. Try again in {minutes} minutes. | محاولات كثيرة. حاول مرة أخرى بعد {minutes} دقيقة. |
| `errors.NOT_AUTHENTICATED` | Your session ended. Please sign in again. | انتهت الجلسة. يرجى تسجيل الدخول مرة أخرى. |
| `errors.SELF_CHANGE_NOT_ALLOWED` | You can't change your own role or deactivate yourself. | لا يمكنك تغيير دورك أو إيقاف حسابك بنفسك. |
| `password.changeRequired` | Choose a new password to continue. | اختر كلمة مرور جديدة للمتابعة. |
| `users.title` | Users | المستخدمون |
| `users.create` | Create user | إنشاء مستخدم |
| `roles.ADMIN` / `UPLOADER` / `VIEWER` | Admin / Uploader / Viewer | مدير / رافع ملفات / مشاهد |

(Business doc S-06 says "invite"; email invites are 1.1, so the button is "Create user".)

## 5. API changes (update `api/openapi.yaml` first, then `pnpm gen:api`)

Existing operations used as-is: `POST /auth/login`, `POST /auth/logout`, `GET /me`, `PUT /me/password`,
`GET /users`, `POST /users`, `PUT /users/{userId}`, `POST /users/{userId}/reset-password`.

| Change | Why |
|---|---|
| New error code `SELF_CHANGE_NOT_ALLOWED` (409) on `PUT /users/{userId}` and `POST /users/{userId}/reset-password` | No self-lockout rule (§3) |
| `PUT /me/password`: add `403` (CSRF / not allowed) | Every POST/PUT can fail CSRF |
| `POST /users/{userId}/reset-password`: add `400`, `401`, `409` | Validation, no session, self-reset |
| `GET /users`: add `400` (bad sort/size), `401` | Paging rules |
| `PUT /users/{userId}`, `POST /users`: add `401` | No session |
| `POST /auth/login` `429`: own response with `Retry-After` header and code `TOO_MANY_ATTEMPTS` | Today it points at the generic `Problem` |
| Password fields: `maxLength: 72` + description "max 72 bytes in UTF-8 (BCrypt)" | Decision D-3 |
| `api-conventions.md`: `PASSWORD_CHANGE_REQUIRED` allows `GET /me` and `POST /auth/logout` too; add `SELF_CHANGE_NOT_ALLOWED`; add "CSRF bootstrap" note | Matches §3 |
| (If D-1 = yes) `GET /sites` read-only list moves from F2.1 to F1.3 | Site picker in the user dialog |

**CSRF bootstrap:** the SPA calls `GET /api/me` on start. The answer (200 or 401) also sets the `XSRF-TOKEN`
cookie, so the very first POST (sign-in) already has a token. Spring Security's SPA CSRF setup does this
(cookie-to-header, token rendered on every response); the exact API is checked against Spring Security 7 docs in F1.1.

### Role matrix (F1 endpoints)
| Endpoint | anonymous | VIEWER | UPLOADER | ADMIN |
|---|---|---|---|---|
| `POST /auth/login` | ✔ | ✔ | ✔ | ✔ |
| `POST /auth/logout` | 204 | ✔ | ✔ | ✔ |
| `GET /me` | 401 | ✔ | ✔ | ✔ |
| `PUT /me/password` | 401 | ✔ | ✔ | ✔ |
| `GET/POST /users`, `PUT /users/{id}`, `POST /users/{id}/reset-password` | 401 | 403 | 403 | ✔ |
| any other `/api/**` | 401 | deny by default until its feature adds a rule | | |

## 6. Data changes (Flyway, `backend/src/main/resources/db/migration/`)

| File | Content | Task |
|---|---|---|
| `V1__company_users_sites.sql` | `company_settings` (`id smallint primary key check (id = 1)`, names, logo, timezone default `Africa/Cairo`, one default row); `app_user` (email `unique` + `check (email = lower(email))`, `role check in (...)`, `active`, `must_change_password`, `created_at`); `site` (`code unique`, names, city, `active`); `user_site` (PK `(user_id, site_id)`, FKs, index on `site_id`) | F1.1 |
| `V2__spring_session.sql` | `spring_session` + `spring_session_attributes`, copied from Spring Session JDBC's `schema-postgresql.sql` for the version Boot 4.2 manages; `spring.session.jdbc.initialize-schema=never` | F1.1 |
| `V3__audit_log.sql` | `audit_log` (`at`, `actor_id` FK, `action`, `entity_type`, `entity_id`, `details jsonb`); index `(entity_type, entity_id)` and `(at desc)` | F1.3 (first audited action) |

**Seed** (`db/seed/`, `local` and `demo` profiles only): one admin, one uploader, one viewer with known
demo passwords and `must_change_password = false`; 2 sites for trying site assignment. The full demo seed is F5.2.

**First admin in production (D-2):** at startup, if `app_user` is empty and `ADMIN_EMAIL` +
`ADMIN_INITIAL_PASSWORD` are set, create that admin with `must_change_password = true` (logged as
"initial admin created for <email>", never the password). If the table is empty and the vars are missing, log a warning.

## 7. Tasks (each ≤ 1 PR, < 400 lines; backlog IDs)

- [ ] **F1.1a** (split of F1.1, see D-5) V1 migration, `identity` domain (`User`, `Role`, email rules), repository,
  BCrypt, first-admin bootstrap, `shared` problem+json handler (400/401/403/404/409/500 + security entry point,
  access-denied and CSRF handlers). Tests: Flyway on Testcontainers, email rules, problem+json shape.
- [ ] **F1.1b** V2 Spring Session JDBC, `POST /auth/login`, `POST /auth/logout`, `GET /me`, session fixation,
  8 h limit, CSRF cookie-to-header. Tests: login ok/fail/inactive, session survives context restart, CSRF missing → 403.
- [ ] **F1.2** Role matrix (`@PreAuthorize`, deny by default), `PASSWORD_CHANGE_REQUIRED` filter + `PUT /me/password`,
  login rate limit. Tests: role × endpoint table, temp-password flow, 429 + Retry-After.
- [ ] **F1.3** V3 audit log + `AuditService`; users admin API (list paged/sorted, create, update, reset password),
  `SELF_CHANGE_NOT_ALLOWED`, deactivate/role/site change/reset ends sessions (BR-14); (D-1) read-only `GET /sites`.
  Tests: BR09, BR14, duplicates, self-change, paging.
- [ ] **F1.4** Frontend: API client wrapper (CSRF header, 401/403 handling), auth Pinia store, route guards,
  S-01 sign-in, change-password page, app shell (RTL), AR/EN copy. Vitest for store + guard + sign-in form.
- [ ] **F1.5** Frontend: S-06 users table, create/edit dialogs, reset password, role + site selection. Vitest for dialogs.

Order: F1.1a → F1.1b → F1.2 → F1.3 → F1.4 → F1.5 (F1.4 can start after F1.1b).
UI library (PrimeVue + Tailwind, architecture doc) arrives in **F1.4**, its first task that needs tables/dialogs.

## 8. Test plan

| Level | Tests (names carry IDs) |
|---|---|
| **Unit (domain, no Spring)** | `US01_emailIsTrimmedAndLowerCased`, `US01_adminHasNoSiteList`, `US16_adminCannotChangeOwnRoleOrActive`, `US02_sessionOlderThan8hIsExpired` (fixed `Clock`), `NFR04_passwordOver72BytesRejected`, rate-limiter window logic |
| **Integration (Testcontainers PostgreSQL, MockMvc)** | `US02_signInReturnsMeAndSetsSession`, `US02_sameErrorForUnknownEmailWrongPasswordInactive`, `US02_sessionSurvivesRestart`, `BR14_deactivatedUserIsSignedOutAndCannotSignIn`, `BR14_historyKeptAfterDeactivation`, `BR09_userChangesAreAudited_noPasswordInDetails`, `US01_duplicateEmailAnyCaseIs409`, `US16_resetPasswordEndsSessionsAndRequiresChange`, `US16_siteChangeEndsSessions`, V1–V3 migrations apply |
| **Security** | Role matrix as a parameterized test over §5's table (anonymous / VIEWER / UPLOADER / ADMIN); `CSRF_missingTokenIs403`; `PASSWORD_CHANGE_REQUIRED_blocksOtherEndpoints`; `TOO_MANY_ATTEMPTS_after5Failures` |
| **Frontend (Vitest)** | auth store sign-in/out; guard redirects to `/sign-in?redirect=`; 403 `PASSWORD_CHANGE_REQUIRED` → change page; sign-in form shows translated `BAD_CREDENTIALS`; users dialog hides sites for ADMIN; Arabic layout `dir="rtl"` |
| **E2E** | Not in F1 (Phase 6 flows start with sign-in) |
| **Manual (DoD)** | Sign in/out, temp password, users page in Arabic and English in the browser |

## 9. Learning goals (easy mode)
- **Tech I'll learn:** Spring Security filter chain and method security, session cookies vs CSRF tokens,
  Spring Session JDBC, BCrypt (and its 72-byte limit), problem+json error handling, Pinia store + route guards.
- **The part I'll write myself:** optional in P1. Good candidate if I want one: the role-matrix test table (§5),
  because it's a list of facts I already understand.

## 10. Decisions (all approved as recommended on 2026-12-18)

| ID | Question | Decision (approved) | Alternative not taken |
|---|---|---|---|
| **D-1** | The user dialog needs a list of sites, but `GET /sites` is in F2.1. | **Move read-only `GET /sites` into F1.3** (create/edit stay in F2): the dialog works end-to-end in F1. | Keep it in F2 and wire the site picker in F2.3 |
| **D-2** | How is the first admin created in production (seed is local/demo only)? | **Env vars `ADMIN_EMAIL` + `ADMIN_INITIAL_PASSWORD`, used only when no users exist**, must change password at first sign-in: no default password in code. | A one-off Flyway seed with a fixed admin (risky: known password) |
| **D-3** | BCrypt only uses the first 72 bytes; the contract allows 128 characters (Arabic = 2 bytes each). | **Keep BCrypt, max 72 bytes** (contract `maxLength: 72` + server byte check): no new dependency, no silent truncation. | Argon2 (NFR-04 allows it) needs Bouncy Castle |
| **D-4** | "Session ends after 8 hours": absolute or after 8 h idle? | **Absolute 8 h from sign-in** (what US-02 says: the working day), idle timeout also 8 h for cleanup. | Idle-only 8 h (Spring default, slightly less code; a busy user could stay signed in for days) |
| **D-5** | F1.1 (migrations + domain + login + sessions + CSRF + errors) is likely > 400 lines. | **Split into F1.1a and F1.1b** (same 6 h total). | Keep one PR and accept a bigger review |
| **D-6** | Admin changing their own role/active can lock the company out. | **Refuse with 409 `SELF_CHANGE_NOT_ALLOWED`**: simple and guarantees ≥ 1 admin. | Count active admins and refuse only for the last one (more code, same safety) |
| **D-7** | Role/site changes while the user is signed in. | **End that user's sessions** (same mechanism as BR-14): the new access applies immediately. | Re-load role/sites from the DB on every request (one query per request) |

Contract changes from §5 are done in `api/openapi.yaml` and `docs/api-conventions.md` (2026-12-18).
No ADR needed: these decisions refine ADR-003 and the threat model without changing an architecture choice.
