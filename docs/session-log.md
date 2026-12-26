# Session log — P1 ReportHub

One entry per session (template in `../../00-ai-native-sdlc-tutor-roadmap.md` §4). Newest at the bottom.

## Session 0 — 2026-12-05 — Setup
- Goal: a repo Claude can work in safely.
- Done: reviewed and fixed CLAUDE.md (4 issues); switched P1 to easy learning mode; verified toolchain
  (Java 25.0.1, Node 24.14.1, pnpm 10.33.2, Docker 29.9.2 / Compose v5.6.1, Git 2.56); wrote docs/senior-assessment.md.
- I learned (tech): what .gitignore, .editorconfig and .gitattributes protect; Testcontainers vs mocked repositories.
- I learned (AI-SDLC): CLAUDE.md steers every session, so review it against the source docs and check what's missing.
- Decisions / ADRs: P1 runs in easy learning mode (show and explain, no quizzes); Node 24 LTS pinned.
- Problems + how solved: GitHub CLI not installed → create the repo on github.com.
- Next session: Session 1 — Discover (challenge the business doc, answer Q-1…Q-4, cut the MVP).

## Session 1 — 2026-12-05 — Discover
- Goal: own the requirements and cut a real MVP.
- Done: challenged the business doc (14 gaps fixed); added US-16, US-17, BR-10…BR-14, S-09; answered Q-1…Q-4;
  wrote the MVP cut and risk ranking (doc v0.2).
- I learned (tech): row limit vs KPI threshold; why column locking protects stored JSONB rows.
- I learned (AI-SDLC): a gap fixed in the doc costs one line; found in code it costs a rewrite. Conflicts hide
  between sections (US-01 email invite vs email being 1.1).
- Decisions / ADRs: Q-1 formulas → 1.1 · Q-2 one company · Q-3 ECharts · Q-4 Brevo SMTP (tentative).
- Problems + how solved: push to GitHub blocked by the auto-mode safety check → push run manually.
- Next session: Session 2 — Architect (7 ADRs, C4 diagrams, threat model).

## Session 2 — 2026-12-05 — Architect
- Goal: know why every technology is there.
- Done: ADR-001…007 (Proposed); C4 context + container diagrams in the architecture doc (§1.1);
  STRIDE-light threat model (docs/threat-model.md); challenged in-memory sessions.
- I learned (tech): same origin and cookies; CSRF; Arabic shaping in PDFs; why free-tier sleep matters for sessions.
- I learned (AI-SDLC): ADRs record options and reasons, not just the choice; decisions can conflict across ADRs.
- Decisions / ADRs: sessions stored in Postgres via Spring Session JDBC (ADR-003 challenge: Render sleep would
  sign users out, breaking US-02). ADR-004 and ADR-005 wait for Session 3 measurement/spike.
- Problems + how solved: —
- Next session: Session 3 — Design (ER diagram, openapi.yaml, error codes, Arabic PDF spike, JSONB duel, test strategy).

## Session 3 (Part A) — 2026-12-05 — Design: data + API contract
- Goal: data model and API contract agreed before any feature code.
- Done: docs/data-model.md (ER diagram, rules in the DB, migration plan V1…V6, seed plan); api/openapi.yaml
  (27 operations, refs checked); docs/api-conventions.md (problem+json, 17 error codes, row error codes, paging);
  docs/test-strategy.md (levels, rules, risk → test map). ADR-001…003, 006, 007 accepted.
- I learned (tech): partial unique index for BR-01; why Flyway versions follow creation order; contract-first.
- I learned (AI-SDLC): verify generated artifacts with a check (refs, ids) instead of trusting them.
- Decisions: no alert table (alert = kpi_value severity ≠ OK); kpi_value holds only the active upload's KPIs;
  one threshold per KPI with direction; template_site for BR-13; no DELETE endpoints (deactivate instead).
- Problems + how solved: migration numbering bug (audit log V6 created before V4) → renumbered by creation order.
  npx Redocly lint blocked by auto mode → light Node ref check now; full lint added as a dev dependency in T0.
- Next: Session 3 Part B — Arabic PDF spike (ADR-005) and JSONB measurement (ADR-004).

## Session 3 (Part B) — 2026-12-05 — Design: spikes
- Goal: settle ADR-004 and ADR-005 with evidence before planning features.
- Done: Arabic PDF spike (pass) and JSONB vs typed-table measurement on 936,000 rows; results in
  docs/spikes/S3B-results.md; ADR-004 and ADR-005 accepted. Spike code on branch spike/session-3b (not merged).
- I learned (tech): bidi trap (number + unit flips in RTL → wrap in dir="ltr"); JFreeSVG size quirk; fonts must be
  bundled; EXPLAIN ANALYZE; JSONB costs 2–5× on raw rows but precomputed KPIs make the dashboard identical.
- I learned (AI-SDLC): a spike answers one question with evidence, then is thrown away; look at the real output
  (rendered PNG), don't trust "it ran".
- Decisions / ADRs: ADR-004 Accepted (JSONB), ADR-005 Accepted (OpenHTMLtoPDF) with 3 rules for F6.
- Problems + how solved: Maven Central TLS handshake failure → retry worked; SVG fix regex missed (single quotes)
  → inspected the real SVG output, fixed.
- Next session: Session 4 — Plan (backlog with estimates, slash commands, T0 walking skeleton).

## Session 4 — 2026-12-05 — Plan
- Goal: a backlog I can execute one PR at a time.
- Done: docs/backlog.md (T0 + F1–F7 split into 27 tasks ≤ 1 PR, estimates, Definition of Done, honest timeline);
  .claude/commands/ (spec, plan-feature, implement, review, session-end) adapted to easy mode;
  docs/specs/T0-walking-skeleton.md (Draft).
- I learned (tech): what a walking skeleton proves; one deployable via multi-stage Docker.
- I learned (AI-SDLC): vertical slices and small PRs; saved prompts (slash commands) make the loop repeatable;
  estimates before building make planning honest.
- Decisions: build order T0 → F1 → F2 → F3 → F4 → F5 → F7 → F6; total estimate 156 h (~13–16 weeks at 10–12 h/week)
  vs the 3–4 weeks in the portfolio README → timeline decision pending.
- Problems + how solved: —
- Next session: approve the T0 spec + timeline, then build T0.1 (first code).

## Session — 2026-12-18/19 — F2–F7 specs, F1 finished in autopilot
- Goal: approve all remaining specs, then finish F1 (sign-in & users) end to end.
- Done: specs F2–F7 approved (branch docs/specs-F2-F7); F1.2-3 rate limit + 4 security-review hardening commits;
  F1.3a audit log + read-only sites; F1.3b users admin API; F1.4 sign-in, change password, app shell (PrimeVue,
  Tailwind 4, typed openapi-fetch client); F1.5 users screen. Backend 194 tests, frontend 49 tests, all green.
- Decisions / ADRs: ADR-008 pin PrimeVue ~4.5 (MIT) because PrimeVue 5 and PrimeIcons 8 need a PrimeUI license
  key; delivery mode = autopilot per feature (plans by Claude, review per feature); production-ready code rule.
- I learned (tech): check-then-act races (atomic tryAttempt), ending sessions after commit, X-Forwarded-For trust,
  N+1 with @BatchSize, open-redirect protection, crypto-random passwords, dependency licenses can change per major.
- Problems + how solved: Docker Desktop closed (started it); automated security review found limiter bypasses
  (fixed in 3 rounds); PrimeVue 5 license badge (pinned v4.5, ADR-008); OS dark mode turned inputs black (light only).
- Next: review F1 (PRs on the stacked branches), then F2 in autopilot.

## Session — 2026-12-19 — F2 and F3 in autopilot
- Done: F2.1 sites API + V4 checks, F2.2 company settings + logo, F2.3 screens; F3.1a V5 + template rules, F3.1b
  templates API (row lock, KPI-change event), F3.2 empty Excel template (POI 6.0.1), F3.3a list, F3.3b editor.
  Backend 301 tests, frontend 83 tests, all green; PRs #19–#21 (F2) and the F3 stack.
- Decisions: admin-only endpoints also refused at URL level (body validation ran before @PreAuthorize);
  messages translated when shown (language switch); field-specific error wording (fieldErrors.byField).
- I learned (tech): magic bytes and decompression bombs, deferrable unique constraints, select ... for update
  to serialise a race (tested with two transactions), Postgres aborts a transaction after one failed statement,
  PowerShell traps (comma vs +, R alias, .NET relative paths).
- Next: review F2/F3, then F4 (upload & validation, risk #1).

## Session — 2026-12-19 — F4 started (F4.1, F4.2, F4.3a); stopped before F4.3b
- Done (stacked branches, all pushed, no PRs opened yet): F4.1 `feat/F4.1-validators` pure validators (cells,
  headers AR/EN, rows, 50,000-row stop, 1,000-error cap); F4.2 `feat/F4.2-streaming-readers` file type detection,
  streaming xlsx (own SAX handlers) and CSV readers, `memoryTest` (9.4 MB, 50,000 rows, -Xmx384m, ~5 s) + 2
  hardening commits; F4.3a `feat/F4.3a-kpi-data` V6/V7, KPI math, severity, KpiService, UploadRows port.
  Backend 399 tests (incl. memoryTest), all green. Plan: `docs/plans/F4-plan.md`.
- Decisions: datasets exposes its template model with a type-level `@NamedInterface("model")` (repository stays
  internal; proved by a probe that made the Modulith test fail); new row code `EXTRA_VALUE`; new 415 reason
  `TOO_MANY_COLUMNS`; Apache Commons CSV 1.14.1 added (Apache-2.0); the UploadRows JDBC adapter moved from
  F4.3b into F4.3a.
- I learned (tech): why XSSFWorkbook runs out of memory and SAX doesn't; Excel stores 23.4 as 23.399999999999999;
  OLE2 = old .xls and encrypted .xlsx; strict UTF-8 decoding; a limit filter must read input exactly like the
  real parser does, or it can be bypassed (parser differential).
- Problems + how solved: 3 automated security-review rounds on the readers (wide CSV records, styled cells at
  column XFD, long XML tags, quote handling) fixed in `dd0f1b2` and `c9f76d8`. I pushed f9926ff with 7 failing
  tests (KpiServiceTests left data in a shared test database); fixed in 32c6e9f. Commits are now gated on a
  green build.
- Next session, in this order:
  1. **Open security finding (medium) on F4.2:** `ReaderLimits.XmlTagLimit` counts bytes, but an xlsx part saved
     as UTF-16 could make the byte view differ from the parser's. Fix: decode each XML part with a strict UTF-8
     decoder into a Reader, apply the tag limit on characters, pass it with `InputSource.setCharacterStream`
     (Excel always writes UTF-8; anything else → DAMAGED), plus a test with a UTF-16 part.
  2. F4.3b upload use case (`POST /api/uploads`): check order of spec §3, two passes, supersede, batch insert
     (`reWriteBatchedInserts=true`), KPIs, audit, 422 body with `totalErrors`/`truncated`, `reason` on 415, and a
     limit on concurrent file checks (memory when several big uploads arrive at once).
  3. F4.4 list + history, F4.5 upload screen, then the F4 review stop and PRs.

## Session — 2026-12-23 — F4 finished (F4.3b, F4.4, F4.5) in autopilot
- Done: open security item fixed first (xlsx parts read as strict UTF-8 characters), then F4.3b `POST /api/uploads`
  (check order of spec §3, two passes, supersede, batch insert, KPIs, audit, 422 with totals, 415/413 reasons,
  concurrency gate), F4.4 list + history, F4.5 upload screen (pickers, replace warning, drag-and-drop, progress,
  translated error table, history; AR/EN). Backend all green incl. memoryTest; frontend 96 tests.
- Security review: 8 more findings on the readers and the use case, all valid, all fixed with tests: comments /
  CDATA / processing instructions in xlsx parts, a strict XML declaration, repeated or backwards rows and cells,
  the template assignment re-checked under the lock, PostgreSQL error details off, a 60 s check budget enforced
  inside the readers, one check per user at a time.
- Decisions: upload progress with XMLHttpRequest (fetch has none, D-10); Tomcat max-swallow-size 12 MB so a
  slightly-too-big file gets a clean 413; new codes SERVER_BUSY (503) and TEMPLATE_NOT_ASSIGNED; `reason` on
  415/413; identity.UserNames and analytics Severity exposed as single named types.
- Browser check (local): valid Arabic CSV accepted, CSV with 3 errors rejected with translated rows and nothing
  saved, corrected file replaced version 1 (history, KPIs and audit checked in the database), Windows-1256 CSV
  refused with the "save as CSV UTF-8" hint. Fixed one bidi bug found there (Arabic times in the history table).
- Local data: template "Climate (demo)" (id 2) on WH-01 with two November uploads.
- Next: review F4 (PRs), then F5 dashboard.

## Session — 2026-12-23 — F5, F7, F6 and H1–H4 in autopilot (stopped before D1)
- Done: F5 dashboard (domain roll-ups and period rules, `GET /api/dashboard` with BR-05 in SQL, demo seed through
  the real upload path, dashboard screen with filters in the URL, ECharts trend and by-site charts); F7 thresholds
  (API with one-statement re-marking under the template lock, screen S-08, alert badges after upload); F6 PDF
  (OpenHTMLtoPDF + Thymeleaf, Noto fonts, bidi isolates, SVG charts, reports screen, Export PDF from the dashboard);
  H1 security fixes; H2 Playwright E2E on the real image; H3 demo mode; H4 accessibility and performance.
  PRs #33–#46, stacked on #32.
- Measured: NFR-01 dashboard median 8 ms on 911,810 rows; PDF Arabic 10 pages 2.8 s, ~105 MB of 384 MB heap;
  mobile Lighthouse (signed in) dashboard 85, upload 94, reports 99, thresholds 95, accessibility 100 everywhere;
  E2E 6/6 (2 flows + axe in English and Arabic).
- Decisions: `demo` module (ADR-009) with `local`/`demo` profiles only; Batik SVG generator instead of JFreeSVG
  (GPL) for PDF charts (ADR-005 updated); thresholds written in words in the PDF (the fonts have no "≥"); demo
  admin has its own secret and is not advertised; demo restrictions as an `AccountPolicy` port in identity.
- I learned (tech): GROUPING SETS for several roll-ups in one scan; Unicode isolates (LRI/PDI) to keep numbers in
  order inside Arabic text; a zip bomb hides in parts a parser reads whole, so caps go by content type; async
  components move a heavy library off the first paint; colour contrast is measurable (4.5:1).
- Problems + how solved: five security-review rounds on the zip pre-check and three on demo mode, all fixed with
  tests; createPDF closed the document (use createPDFWithoutClosing); Arabic legend order reversed (isolates);
  vue-echarts height grew without bound (fixed-height wrapper); Lighthouse needed a really signed-in browser
  (Chrome over CDP, signed in through the form). In H4 I first started the demo image on the dev database by
  mistake (DB_NAME from infra/.env): the seeder skipped it and nothing changed, checked in the database.
- Found in H4: rotating DEMO_PASSWORD on a seeded demo broke sign-in for the public accounts until the nightly
  reset; fixed (`eb0ea18`).
- Next: review and merge PRs #11–#46 in order; decide whether to publish a demo admin account; then D1 deploy
  (Neon + Render, needs your accounts and secrets; choose a fresh DEMO_PASSWORD there).

## Session — 2026-12-25/26 — Go live, showcase and release 1.0.0
- Done: demo and production both public from one PC through Tailscale Funnel (ports 443 and 8443, ADR-011);
  README, case study, screenshots and a captioned 78 s video; version 1.0.0 with a coverage check. PRs #49–#52 and
  the release PR.
- Decisions: demo on the main link, production on 8443; separate session cookie names, because browsers share
  cookies between ports of one host; 1 GB memory limit per app; the unused Neon project was deleted.
- I learned (tech): Funnel passes the public name in the `Host` header; `@SpringBootApplication` also scans
  `@ManagementContextConfiguration` classes in its own packages, so Boot's child-context rule doesn't protect them;
  `<bdi>` keeps a Latin name from scrambling an Arabic date.
- Problems + how solved: every public page returned 403 although all tests passed. The localhost-only filter of the
  management port also ran on the public port, and every test used `localhost`. Reproduced with one header, then with
  a failing test (`PublicHostNameTests`), then fixed. The PC once ran out of memory during a test run (406 tests had
  passed, none failed); run the suite without Docker builds or an IDE Java server beside it.
- Next: first production admin sign-in with a new password; portfolio entries; then P5 (portfolio site).

## Session — 2026-12-26 — Hosted demo prepared (D4), P1 closed out
- Done: production admin password changed and the app restarted; Upwork profile and first catalog service published;
  hosting plan D4, its rehearsal, a hand-started image workflow, and a demo reset at start-up.
- Decisions: SnapDeploy + Neon for the demo (ADR-012), because Aiven's ports are blocked there; production stays on the PC.
- I learned (tech): a virtual thread that waits during class loading keeps its real thread (*pinned*). With one CPU
  that is the only one, so the whole app stops.
- Problems + how solved: in a container with 0.25 CPU the app stopped answering during the first PDF, with no error in the
  log. A thread dump showed the only carrier thread waiting for the jar file's lock; 2 of 2 containers hung with virtual
  threads and 0 of 2 without. Fixed with one host setting.
- Next: sign up at Neon and SnapDeploy, publish the image, deploy, run the checks; then P2.

## Session — 2026-12-26 — Hosted demo live (D4), P1 finished
- Done: PR #54 merged, image 1.0.1 published, demo running on SnapDeploy + Neon, links moved to it. The PC demo is the backup.
- Decisions: 112 MB heap and Java's quick compiler on this host (ADR-012).
- I learned (tech): the heap is only part of a Java process. Class data, compiled code and threads need memory too, so
  "75 % of the container" can be too much in a small one. When a container is killed for memory, the app logs nothing.
- Problems + how solved: a 4-character demo password stopped the start; the minimum is 10. Then the app died during the first,
  second or third PDF although the rehearsal had passed. The first fix (160 MB heap) wasn't enough; repeating the failure while
  recording the log, then changing only memory settings, showed the cause.
- Next: client address check, look at the reset after a day asleep, then P2 (BookingDesk) in a new session.
