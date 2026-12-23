# ADR-009: A `demo` module for demo data and demo mode

- **Status:** Accepted (2026-12-23, autopilot; reviewed with F5)
- **Date:** 2026-12-23
- **Traces to:** G-4 (portfolio demo), NFR-01, NFR-06 · spec F5 §6 / D-2 · backlog F5.2, H3

## Context
F5.2 needs a seeder that creates the company settings, 18 sites, 2 templates, thresholds, 3 users and 24 months of
uploads (≈ 936,000 rows), and H3 adds a demo banner and a nightly reset. That code touches six modules. It must
never run in production, and the real modules must not grow demo-only branches.

## Options considered
| Option | Pros | Cons |
|---|---|---|
| A. New module `demo` (chosen): uses only other modules' `application` services; nothing depends on it; its beans exist only in the `local` and `demo` profiles | One place to delete or switch off; Spring Modulith proves no real module depends on demo code | One more module in the list |
| B. Put the seeder in `ingestion` (it already depends on most modules) | No new module | Ingestion would create users, sites and templates: not its job; demo code mixed with the riskiest module |
| C. SQL seed script (`generate_series`) | Fast | A second KPI implementation in SQL that can disagree with the real one (spec F5 D-2 rejected it) |

## Decision
We will use **A**. Rows go through `UploadService.acceptRows`, the same checks, lock, supersede, KPIs and audit as a
file upload, with only the file reading skipped. Demo accounts are created by `identity.application.DemoAccounts`,
a bean that exists only in the `local` and `demo` profiles. The seeder refuses to start when `prod` is active.

## Consequences
- Positive: the demo can never disagree with real uploads; prod has no demo beans at all; easy to remove.
- Negative / risks: seeding takes about a minute on first start; a crash in the middle leaves a partial demo (the
  setup is one transaction, the uploads are not); H3's nightly reset fixes that by starting from empty.
- What would make us revisit this: a need for several demo data sets, or seeding time over 2 minutes.

## Learning notes (tutor mode)
A module that only *uses* others and that nobody uses is easy to remove: the dependency arrows all point away from it.

## Update 2026-12-23 (H3): demo mode
`DemoInfoController` (public `GET /api/demo`, local + demo profiles: the sign-in banner), `DemoAccountPolicy` (an
implementation of identity's `AccountPolicy` port) and the nightly `DemoReset` (demo profile only). The public password opens the uploader and viewer only; the admin has a
separate secret, so publishing the demo never hands out ADMIN.


**Decision confirmed (2026-12-23):** the demo admin stays private. It is never shown in the banner or in
`GET /api/demo`; `DEMO_ADMIN_PASSWORD` is a deployment secret (or unset, so the admin gets a random password
nobody knows). Visitors see the uploader and viewer only; the admin screens are shown in the README instead.
