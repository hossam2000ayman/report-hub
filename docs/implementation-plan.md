# P1 ReportHub — Implementation plan (F1 → live)

- **Date:** 2026-12-18 · **Status:** Approved (2026-12-18)
- **Builds on:** `docs/backlog.md` (tasks + estimates), `docs/specs/` (one spec per feature), CLAUDE.md (easy mode, DoD)
- **Doesn't change:** scope, ADRs, the API contract, or the task list. It adds the order, the dates, the tooling and
  the daily loop, so each task can start with one command.

## 1. Where we are

| Item | State |
|---|---|
| T0.1–T0.4 walking skeleton | ✅ merged on `main` (6 h actual vs 13 h estimate) |
| F1 spec (`docs/specs/F1-sign-in-and-users.md`) | Draft on branch `docs/F1-spec`, not committed; 7 open decisions (D-1…D-7) |
| `docs/backlog.md` | T0 actuals added, not committed |
| Remaining work | F1–F7 = 122 h, Phases 6–8 = 21 h → **143 h** |
| Target | P1 live by mid-March 2027 (decision 2026-12-05) |

## 2. Gate 0 — before any F1 code (this week, ~1 h) · steps 1–2 done 2026-12-18, step 3 waits for my OK

1. **Decide D-1…D-7** in the F1 spec §10. All 7 recommendations are sound; approving them as written is the fast path:
   D-1 read-only `GET /sites` in F1.3 · D-2 first admin from env vars · D-3 BCrypt, max 72 bytes ·
   D-4 absolute 8 h session · D-5 split F1.1 into F1.1a/F1.1b · D-6 409 `SELF_CHANGE_NOT_ALLOWED` · D-7 end sessions on role/site change.
2. Set the spec status to **Approved**, update `api/openapi.yaml` + `docs/api-conventions.md` per spec §5, run
   `pnpm -C frontend lint:api`.
3. Commit the spec + backlog on `docs/F1-spec` → PR → CI green → merge (my OK at each step).

## 3. Framework tooling ("best practice" layer)

No tool can promise code that is 100 % best practice. What gets close is: **current official docs** in front of
Claude while it writes, **the running app** to check against, **rules written down** (CLAUDE.md, ADRs, DoD), and
**tests + CI + my review** on every PR. The plan uses all four.

| Need | Tool | State | Used for |
|---|---|---|---|
| Current docs (Spring Boot 4.2, Spring Security 7, Spring Session, Modulith 2.2, Vue 3.5, Pinia, vue-i18n, PrimeVue) | **Context7 MCP** (docs MCP) | ✅ installed 2026-12-18 (user scope) | Every `/plan-feature`: "check the API against the docs for the pinned version", e.g. the SPA CSRF setup in F1.1b |
| Running Spring app | **spring-boot-runtime MCP** | ✅ installed (global) | After `bootRun`: check mappings (role matrix), beans, conditions, health, change log levels. Needs Actuator endpoints exposed in the `local` profile only |
| Module boundaries | Spring Modulith `verify` test | ✅ in T0.1 | Fails the build if `identity` reaches into another module's internals |
| Formatting / lint | Spotless, oxlint, ESLint, Prettier, Redocly | ✅ in CI | DoD 3–4 |
| Security pass | `/security-review` | ✅ available | H1, plus once after F1.2 (auth is the riskiest code early on) |
| Frontend in the browser | built-in browser pane | ✅ | DoD 6: check every UI task in Arabic and English |

`next-devtools` is installed too but is for Next.js; it's for P2, not P1.

Context7 was added with this command (user scope, so every project gets it; `cmd /c` is needed for `npx` on Windows):
```powershell
claude mcp add --scope user context7 -- cmd /c npx -y @upstash/context7-mcp
```

## 4. Spec Kit for P1?

P1 already runs the same spec-driven loop with its own commands. **Decision (2026-12-18): keep the P1 commands
and start GitHub Spec Kit from P2.** Migrating now would cost a session and rewrite docs that already work.

| Spec Kit step | P1 equivalent |
|---|---|
| `/speckit-constitution` | `CLAUDE.md` + ADRs + Definition of Done |
| `/speckit-specify` + `/speckit-clarify` | `/spec F<n>` → spec with §10 open decisions |
| `/speckit-plan` | `/plan-feature F<n>` |
| `/speckit-tasks` | spec §7 + `docs/backlog.md` |
| `/speckit-analyze` | `/review` |
| `/speckit-implement` | `/implement <task-id>` |

Alternative: add Spec Kit to P1 now (`specify init --here`, then map the existing docs into `.specify/`).

## 5. The loop for every task (one PR each, < 400 lines)

| Step | Where | What |
|---|---|---|
| 1. Plan | PC · Claude Code | `/plan-feature <F>` → files, migrations, contract changes, tests first. Claude checks the docs MCP for the pinned versions |
| 2. Approve plan | **Phone · Duet** or PC | Read the plan, reply OK / change |
| 3. Build | PC · Claude Code | `/implement <task-id>`: failing tests → code → format/lint/tests → run app (+ runtime MCP / browser AR+EN) |
| 4. Review | PC | Diff walkthrough with the senior checklist (`../02-senior-growth-track.md` §5) |
| 5. Commit + PR | PC, **my OK** | Branch `feat/<task-id>-<name>`, PR links US/BR IDs |
| 6. CI + merge | **Phone · Duet** or GitHub app | Check CI is green, merge |
| 7. Log | PC | `/session-end`: backlog actual hours, session log, README tracker |

**Claude Duet's job (phone):** it doesn't write the code. It keeps the loop moving when I'm away from the PC:
morning reminder of today's task, read plans and PR descriptions, approve or ask questions, start or check
Claude Code sessions from the Duet app, and a weekly estimate-vs-actual check. It shares the Claude usage limit
with Claude Code, so heavy Duet tasks on build days are a bad idea.

## 6. Schedule (10–12 h/week, start 2026-12-21)

| Week | Dates | Tasks | Est (h) | Milestone |
|---|---|---|---:|---|
| 1 | Dec 21–27 | Gate 0, F1.1a, F1.1b | 7 | Sign-in works (API) |
| 2 | Dec 28–Jan 3 | F1.2, F1.3 | 10 | Roles, temp password, users API |
| 3 | Jan 4–10 | F1.4, F1.5 | 11 | **F1 done**: sign in + users in the browser (AR/EN) |
| 4 | Jan 11–17 | F2.1–F2.3 | 12 | **F2 done** → **estimate check** (backlog rule: > 25 % over → revisit scope) |
| 5 | Jan 18–24 | F3.1, F3.2 | 9 | Templates API + Excel download |
| 6 | Jan 25–31 | F3.3, F4.1 | 13 | **F3 done**; validators (risk #1 starts) |
| 7 | Feb 1–7 | F4.2, F4.4 | 10 | Streaming parsers, 10 MB / 384 MB heap test |
| 8 | Feb 8–14 | F4.3, F4.5 | 13 | **F4 done**: upload end to end |
| 9 | Feb 15–21 | F5.1, F5.2 | 10 | Dashboard API + demo data |
| 10 | Feb 22–28 | F5.3, F7.1 | 12 | **F5 done**: live dashboard |
| 11 | Mar 1–7 | F7.2, F6.1 | 13 | **F7 done**; PDF service |
| 12 | Mar 8–14 | F6.2, H1, H2 | 10 | **F6 done**; security review; E2E |
| 13 | Mar 15–21 | H3, H4, D1 | 10 | **Live on a public URL** |
| 14 | Mar 22–28 | S1 + buffer | 4+ | README, GIF, demo video, case study → freelance profiles |

Buffer: weeks 13–14 absorb ~1 week of slip and still go live in March. If the week-4 check shows > 25 % over,
the first scope candidates to cut to 1.1 are F2.2 (logo upload) and the Branch Sales dataset in F5.2.

## 7. Risks to watch

| Risk | Early signal | Response |
|---|---|---|
| Spring Security 7 / Boot 4.2 APIs differ from older examples | Plan cites a deprecated API | Docs MCP check in every plan; spring-boot-runtime MCP to confirm the filter chain and mappings |
| F4 parser memory (risk #1) | 10 MB test fails at `-Xmx384m` | SAX streaming only; spike before F4.2 if needed |
| Arabic PDF (risk #2) | Spike rules broken in F6.1 | Follow the 3 rules from `docs/spikes/S3B-results.md` |
| Time (full-time job + freelance tracks) | 2 weeks under 8 h | Drop to one task per week; the schedule moves, the scope doesn't, until the week-4 check |
| Usage limits shared with Duet / freelance runs | Limit hit mid-task | Build days = Claude Code only; Duet for short check-ins |

## 8. First command after approval

```text
/plan-feature F1
```
(It plans F1.1a, the first unfinished F1 task, once the spec is Approved.)
