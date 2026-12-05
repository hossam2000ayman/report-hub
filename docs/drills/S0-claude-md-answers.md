# 🔒 Answers: Review exercise #1 (CLAUDE.md draft). Don't open until you've written your review!

Seeded issues: 4 (2 wrong, 1 harmful absolute, 1 missing).

1. **[major] Product paragraph: "connects to on-site sensors for real-time readings."**
   Contradicts the business doc: non-goal "No live sensor/IoT integration (files only)". A wrong product summary in
   CLAUDE.md is dangerous because Claude reads it every session and may design for IoT ingestion.
   *Lesson:* review docs against their source of truth, not against "sounds good".

2. **[blocker] Never: "write tests that hit a real database; mock the repositories."**
   Contradicts the architecture (Testcontainers + PostgreSQL for integration tests). Mocking repositories would hide
   exactly the bugs that matter here: KPI SQL, partial unique index (BR-01), JSONB queries, Flyway migrations.
   *Lesson:* "fast tests" is not a reason to stop testing the risky part. Unit tests for pure rules, real DB for persistence.

3. **[major] Never: "refactor existing code; only add new code."**
   Absolute rules that block refactoring lead to duplication and rot. Seniors refactor *safely*: behind tests,
   in small separate commits, without behavior change.
   *Better rule:* "Never mix refactoring and behavior changes in the same commit; refactor only with tests green before and after."

4. **[major] Missing: employer-code/IP rule and personal-data rule.**
   The template had "Never use code, names or designs from my employer's projects" and "Never log passwords, tokens,
   file contents or personal data". Both are missing. For a public portfolio, the employer rule protects your job,
   and uploaded files may contain personal data.
   *Lesson:* a review also checks **what's missing**, not only what's there.

**Scoring:** 1 point per issue found with a correct "why". 4/4 = senior-level doc review. Record it in `docs/drills/scoreboard.md`.
