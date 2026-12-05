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
