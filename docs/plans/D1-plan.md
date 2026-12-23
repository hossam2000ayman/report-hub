# D1 plan: deploy the public demo (Render + Neon)

Status: **Approved 2026-12-23, built** · Backlog D1 · ADR-007 (hosting), ADR-009 (demo module), ADR-003 (sessions)

## Goal

The public demo runs at a Render URL: the production Docker image with the `demo` profile, on a Neon
PostgreSQL database, deployed automatically when `main` passes CI, kept awake by UptimeRobot, with a
runbook so anyone can redeploy, rotate secrets or recover it.

## What the free tiers mean for us (checked 2026-12-23)

| Limit | Source | Consequence for ReportHub |
|---|---|---|
| Render free: ~512 MB RAM, a small CPU share, sleeps after 15 min without traffic, 750 instance hours a month | render.com/docs/free | Heap stays at 75 % (384 MB, what the PDF memory test proved). A smaller demo seed (fewer readings a day) so start-up and the nightly reset finish quickly. One service awake all month (744 h) fits in 750 h. |
| Neon free: 100 CU-hours a month, 1 GB storage, scale to zero after 5 min idle | neon.com free plan FAQ | At 0.25 CU, Neon can be awake ~400 h a month, **not** all month (744 h). Anything that queries the database every few minutes keeps it awake and burns the quota. |
| Render "After CI checks pass" auto-deploy (`autoDeployTrigger: checksPass`) | Render changelog, May 2025 | Deploys only when CI on `main` is green. No deploy hook secret in GitHub needed. |

### Three findings from that

1. **Spring Session cleans expired sessions every minute by default** (`spring.session.jdbc.cleanup-cron`
   default `0 * * * * *`). On Neon that query alone keeps the database awake 24/7 and would use up the
   100 CU-hours in about two weeks. → Run the cleanup **hourly** (sessions already expire on read; the
   job only deletes old rows).
2. **`/actuator/health` checks the database.** If Render's health check and UptimeRobot hit it every
   few minutes, Neon never sleeps. → Use the **liveness** group (`/actuator/health/liveness`, no
   database) for both; readiness (with the database) stays available for diagnosis.
3. **Seed size:** the local demo is 160 MB with 96 readings a day. → **24 readings a day** in the hosted
   demo (~40 MB, a quarter of the work at start-up and at the nightly reset); the story (alerts,
   missing months, a replaced version) is the same.

## Changes (one PR, < 400 lines)

| File | Change |
|---|---|
| `render.yaml` (new) | Blueprint: one Docker web service, free plan, `healthCheckPath: /actuator/health/liveness`, `autoDeployTrigger: checksPass`, env vars (`SPRING_PROFILES_ACTIVE=demo`, `REPORTHUB_DEMO_READINGS_PER_DAY=24`, JVM options); secrets marked `sync: false` (entered in the dashboard, never in git) |
| `backend/src/main/resources/application.yml` | Readiness group includes the database (liveness is on by default in Boot 4); `spring.session.jdbc.cleanup-cron` hourly. *Changed while building:* the Hikari pool stays at its default 10 (Neon's smallest compute allows ~100 connections; 5 would queue requests during uploads) |
| `Dockerfile` | Health check on the liveness URL |
| `backend/src/test/.../HealthProbeTests.java` (new) | Liveness answers UP without the database; readiness includes it |
| `docs/runbook.md` (new) | First deploy step by step; env vars; rotate `DEMO_PASSWORD`; reset the demo by hand; read logs; what to do when Neon's quota runs out; roll back a deploy |
| `docs/adr/007-hosting-one-container-neon.md` | Update: liveness probe, hourly session cleanup, seed size, Neon quota math |
| `docs/threat-model.md` | D1 items: trusted proxy range for Render (`SERVER_TOMCAT_REMOTEIP_INTERNALPROXIES`), secrets only in Render, TLS to Neon (`sslmode=require`) |
| `README.md` | Live demo link (after the first deploy), "first load can take up to a minute" note |

## Who does what

**I do (code, in the PR):** everything in the table above, tests, and the runbook.

**You do (accounts and secrets, I can't and shouldn't):**
1. Neon: create a project (region close to Render's, e.g. Frankfurt), copy the **direct** (not pooled)
   connection details.
2. Render: sign in with GitHub, **New → Blueprint**, pick `report-hub`; enter the secrets when asked:
   `DATABASE_URL` (`jdbc:postgresql://<host>/<db>?sslmode=require`), `DATABASE_USER`,
   `DATABASE_PASSWORD`, a **new** `DEMO_PASSWORD` (10+ characters), and `DEMO_ADMIN_PASSWORD` (or leave it
   unset: the admin gets a random password).
3. UptimeRobot: one HTTP monitor on `https://<app>.onrender.com/actuator/health/liveness`, every 5 minutes.
4. Tell me the URL; I check the deploy with you: sign-in banner, dashboard, upload, PDF, Arabic.

## Checks before the PR

Backend build + tests, frontend gate, the image built and started locally with `render.yaml`'s settings
(profile `demo`, 24 readings a day, `-XX:MaxRAMPercentage=75` with a 512 MB container limit), liveness
answering while the database is stopped.

## Not in D1

Custom domain, a "waking up" screen (UptimeRobot keeps the app awake), paid plans, backups beyond
Neon's built-in history.
