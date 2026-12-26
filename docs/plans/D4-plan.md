# D4 plan: host the public demo for free, without a card (SnapDeploy + Neon)

Status: **Approved 2026-12-26; deployed 2026-12-26** (results in ADR-012) · Builds on ADR-007 (one container), ADR-009 (demo), ADR-011 (public demo)

## Goal

Clients can open the real ReportHub demo while the owner's PC is off, at no cost and without giving a card to anyone.
Production stays on the PC. Only made-up demo data goes to the new host.

Accepted by the owner: 100 running hours a month, and a wait on the first visit.

## Why Neon and not Aiven

The first idea was SnapDeploy + Aiven. **It can't work:** SnapDeploy's free containers can reach ports 1 to 27017 only,
and its docs name Aiven as unreachable because Aiven gives each database a random high port.

| Database | Card? | Works with SnapDeploy? | Decision |
|---|---|---|---|
| Aiven | No | No, port blocked | Rejected |
| **Neon** | No ("no credit card required" on its price page) | Yes, port 5432 | **Chosen.** Used before in this project; our certificate check already supports it |
| Supabase | Not stated on its price page | Not checked | Backup; pauses after a week without use |

Railway is not part of this plan.

## How it works

```
Visitor -> SnapDeploy (HTTPS, one container: Vue + Spring Boot) -> Neon PostgreSQL 17
                         ^
        public image on GitHub's registry (built by GitHub Actions)
```

GitHub builds the image and SnapDeploy pulls it by name. SnapDeploy can also build from the repository, but then it asks
for GitHub's `repo` permission, which covers **all** the owner's repositories, private ones included. We avoid that:
sign up with e-mail and don't connect GitHub.

## Limits and what they mean

| Limit (from the providers' pages, 2026-12-26) | Effect on ReportHub |
|---|---|
| 512 MB memory, 0.25 CPU | Should fit: in our rehearsal with 512 MB and only 0.1 CPU, the peak was about 350 MB. SnapDeploy recommends 2 GB for Java, so test this first |
| 100 running hours a month | Each visit uses at least 15 minutes, so at most about 400 separate visits |
| Sleeps after 15 minutes without visitors | The next visitor sees a waiting page for about 60 to 90 seconds, possibly longer for Java |
| App must start within 5 minutes | Rehearsal: about 2.5 minutes with less than half this CPU |
| 100 requests a minute per visitor, then blocked for 10 minutes | Count the requests of a normal visit before sharing the link |
| Neon: 1 GB storage, 100 compute hours, sleeps after 5 minutes | Demo data is about 48 MB with 24 readings a day (160 MB with 96) |

Don't use an uptime monitor to keep it awake: it would spend the 100 hours in about four days.

## Changes (one small PR)

| File | Change |
|---|---|
| `.github/workflows/demo-image.yml` (new) | Started by hand: build the image for x86-64 and publish it to `ghcr.io/hossam2000ayman/report-hub` with a version tag |
| `backend/.../demo/DemoReset.java` + test | On start-up, reset the demo if the last reset is older than 24 hours. The 03:00 job can't run while the host sleeps, so visitors' uploads would otherwise stay |
| `docs/adr/012-hosted-demo-snapdeploy-neon.md` (new) | The decision, the Aiven finding and the limits |
| `docs/runbook.md`, `docs/threat-model.md` | Set-up, new secrets, how to turn it off, client address check |
| `README.md` | New demo link and a "first visit takes a minute or two" note (only after the checks pass) |

No change to the database schema, API or screens.

## Settings on SnapDeploy

| Name | Value |
|---|---|
| Port (in the panel) and `SERVER_PORT` | `8080` |
| `SPRING_PROFILES_ACTIVE` | `demo` |
| `REPORTHUB_DEMO_READINGS_PER_DAY` | `24` |
| `SPRING_THREADS_VIRTUAL_ENABLED` | `false` (found in step 2: with one CPU the app hangs without it) |
| `JAVA_TOOL_OPTIONS` | `-Xmx112m -XX:+UseSerialGC -XX:TieredStopAtLevel=1 -Xss512k -XX:+UseCompactObjectHeaders` (the planned 75 % heap was killed on the real host) |
| `SERVER_TOMCAT_THREADS_MAX` | `10` |
| `DATABASE_URL` | `jdbc:postgresql://<neon direct host>/<database>?sslmode=verify-full&sslfactory=org.postgresql.ssl.DefaultJavaSSLFactory` |
| `DATABASE_USER`, `DATABASE_PASSWORD` | From Neon, typed by the owner |
| `DEMO_PASSWORD` | New, 10+ characters. It is public: the sign-in page shows it |
| `DEMO_ADMIN_PASSWORD` | Leave out: the admin then gets a random password nobody knows |

## Steps

| # | Who | Action | Stop if |
|---|---|---|---|
| 1 | Owner | Sign up at Neon and SnapDeploy with e-mail | **Either one asks for a card** |
| 2 | Claude | Rehearse here with 512 MB and 0.25 CPU: start time, memory, requests per visit | Over 5 minutes, or out of memory |
| 3 | Claude | Write the PR with tests; the owner approves commit, push and merge | CI is red |
| 4 | Owner | Run the image workflow and make the package public (or approve Claude doing it) | |
| 5 | Owner | Create the Neon database (PostgreSQL 17) and type the settings above into SnapDeploy | |
| 6 | Claude | Run the checks below | Any check fails |
| 7 | Claude | After approval: change the link in the README and GitHub; prepare the text for Upwork and Freelancer.com | |

Doing step 1 first means no code is written if a card turns out to be needed.

## Checks before sharing the link

- Home page and liveness answer 200; `/actuator/env` answers 404; `/api/me` without sign-in answers 401.
- One-click sign-in as viewer and as uploader; a refused file; an accepted file; an Arabic PDF.
- Wake it from sleep and measure the real wait.
- Client address: the sign-in limit must count each visitor separately. SnapDeploy's docs don't say how it passes the
  visitor's address. The private admin is needed for this check, so set `DEMO_ADMIN_PASSWORD` for it and remove it after.
- After a day asleep, the first start resets the data.
- Memory stays under 512 MB during an upload and a PDF.

Result 2026-12-26: all pass, except two that are still open: the client address, and the reset after a day asleep.

## Risks

| Risk | Answer |
|---|---|
| SnapDeploy is new and small; its free plan could change or stop | Keep the PC demo as a backup; the image runs anywhere |
| Its terms allow automatic suspension, also for some Docker build patterns | We publish a finished image, and nothing hides in it. Only demo data is lost if it happens |
| The public database password leaks | It opens demo data only; change it in Neon |
| The 100 hours run out | The demo stops until the next period. Screenshots and the video still work |

## Undo

Delete the container and the Neon project, and put the PC link back in the README. Production is never touched.

## Sources

[SnapDeploy free tier](https://snapdeploy.dev/docs/free-tier) · [scaling and limits](https://snapdeploy.dev/docs/scaling) ·
[GitHub access](https://snapdeploy.dev/docs/github) · [troubleshooting](https://snapdeploy.dev/docs/troubleshooting) ·
[terms](https://snapdeploy.dev/terms) · [Neon pricing](https://neon.com/pricing) ·
[Aiven free PostgreSQL](https://aiven.io/docs/products/postgresql/concepts/pg-free-tier)
