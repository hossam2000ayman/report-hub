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
