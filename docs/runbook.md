# Runbook: ReportHub public demo (Render + Neon)

How the demo runs, how to deploy it the first time, and what to do when something goes wrong.
Decisions behind it: ADR-007 (hosting), ADR-009 (demo module), ADR-003 (sessions in PostgreSQL).

## How it runs

| Part | Where | Notes |
|---|---|---|
| App | Render free web service `reporthub-demo` (Docker, Frankfurt), defined in `render.yaml` | 0.1 CPU, 512 MB; profile `demo`; deploys only when CI on `main` is green (`autoDeployTrigger: checksPass`) |
| Database | Neon free project (AWS Frankfurt, `aws-eu-central-1`) | 100 CU-hours a month, scales to zero after 5 min idle; TLS with the certificate checked (`sslmode=verify-full`, Let's Encrypt root in the JVM's CA list) |
| Uptime | UptimeRobot HTTP monitor, every 5 min | Keeps Render awake (free services sleep after 15 min) without waking Neon |
| Demo data | Seeded on an empty database at start-up; reset every night at 03:00 Cairo time | 24 readings a day ≈ 48 MB; seed ≈ 70 s on Render's CPU |

**Health URLs** (public, no secrets):
- `/actuator/health/liveness`: is the app running? Never queries the database. Render and UptimeRobot use it.
- `/actuator/health/readiness`: can it serve requests? Includes the database; use it to diagnose, not to ping
  (pinging it every few minutes would keep Neon awake and burn the free quota).

**Measured locally with Render's limits (512 MB, 0.1 CPU), 2026-12-23:** up in ~2.5 min (liveness), seed
done ~1.5 min later, peak memory ~350 MB, E2E 6/6 including the PDF. The first requests after a deploy are
slow (the JVM is still warming up); later ones are fast.

## Environment variables

| Variable | Where | Value |
|---|---|---|
| `SPRING_PROFILES_ACTIVE` | `render.yaml` | `demo` |
| `REPORTHUB_DEMO_READINGS_PER_DAY` | `render.yaml` | `24` |
| `JAVA_TOOL_OPTIONS` | `render.yaml` | `-XX:MaxRAMPercentage=75 -XX:+UseSerialGC` |
| `DATABASE_URL` | Render dashboard (secret) | `jdbc:postgresql://<neon direct host>/<db>?sslmode=verify-full&sslfactory=org.postgresql.ssl.DefaultJavaSSLFactory` (Neon shows `postgresql://…?sslmode=require`; write it in this JDBC form, without the user and password, and with **`verify-full`**: `require` encrypts but trusts any certificate, so the app refuses to start with it) |
| `DATABASE_USER`, `DATABASE_PASSWORD` | Render dashboard (secret) | From Neon's connection details |
| `DEMO_PASSWORD` | Render dashboard (secret) | Public password of the demo uploader and viewer, shown on the sign-in page; 10+ characters; **new for this deploy** |
| `DEMO_ADMIN_PASSWORD` | Render dashboard (secret) | Private; never published (ADR-009). Empty = a random admin password nobody knows. Must differ from `DEMO_PASSWORD` |

Secrets live only in Render. Never in git, never in chat, never in an issue.

## First deploy

1. **Neon:** create a project in **AWS Frankfurt** (Postgres 17). Open *Connect*, turn **off** "Connection
   pooling" (use the direct host: one app instance doesn't need PgBouncer), and note host, database, user and
   password.
2. **Render:** sign in with GitHub → **New → Blueprint** → repository `report-hub`, branch `main`. Render
   reads `render.yaml` and asks for the five secrets: enter them now. Render asks **only at this first
   creation**; later changes go through the service's *Environment* page.
3. Wait for the first deploy (build ~10 min, start ~3 min). In *Logs*, look for
   `Demo seed done: 18 sites, 2 templates, … in … s`.
4. **Check:** open the URL → sign-in banner shows the uploader and viewer → sign in as the viewer → dashboard,
   switch to Arabic, download a PDF. Sign in as the uploader → upload a file.
5. **Client address check (threat model, spoofing) — before you share the link.** The login rate limit
   counts failures per client address. Render doesn't document which proxies sit in front of the app
   (community reports: a Cloudflare edge, and Render *appends* to `X-Forwarded-For`). If the app ends up
   seeing a proxy's address, many visitors share one counter and an attacker's failures could block them.
   1. Sign in as the admin, then open `https://<service>.onrender.com/api/diagnostics/client-address`
      from **two different networks** (e.g. home Wi-Fi and your phone on mobile data). It shows only your
      own request; nothing is logged.
   2. Compare `resolvedAddress` with each network's public address (search "what is my IP").
      - **Both match:** done; nothing to set.
      - **Both show the same other address** (a proxy): the proxy's address range must be trusted.
        Send me both answers; I'll set `SERVER_TOMCAT_REMOTEIP_INTERNALPROXIES` to a regex of exactly
        those ranges (e.g. the published Cloudflare ranges plus Render's private one), you add it in
        *Environment*, redeploy, and repeat step 1 until both match.
   3. Never trust `CF-Connecting-IP` / `True-Client-IP` by themselves: a client can send them too unless an
      edge we trust always overwrites them. The endpoint shows them only to compare.
6. **UptimeRobot:** add an HTTP(s) monitor on `https://<service>.onrender.com/actuator/health/liveness`,
   interval 5 minutes, keyword `UP` (optional).
7. Put the URL in `README.md` ("Live demo").

## Everyday tasks

**Deploy a change:** merge to `main`. When CI is green, Render builds and deploys. A failed build leaves the
old version running.

**Roll back:** Render → service → *Events* → pick the last good deploy → *Rollback*. Then fix forward on `main`.

**Rotate `DEMO_PASSWORD`** (e.g. it leaked or the demo was abused): Render → *Environment* → change the value →
*Save, rebuild and deploy* (or *Save and deploy*). At start-up the uploader and viewer take the new password and
their sessions end (DemoSeeder aligns them every start). The banner shows the new value.

**Rotate `DEMO_ADMIN_PASSWORD`:** same steps; the admin's sessions end at every start-up.

**Reset the demo now** (instead of waiting for 03:00): on Neon, run in the SQL editor
`drop schema public cascade; create schema public;` (this **deletes all data**), then on Render *Manual
Deploy → Restart*. Flyway recreates the schema and the seeder fills it again.

**Read logs:** Render → service → *Logs*. The app never logs passwords, tokens or file contents.

## When something is wrong

| Symptom | Likely cause | What to do |
|---|---|---|
| First page takes ~1 min | The service was asleep (UptimeRobot monitor paused or failing) | Check the monitor; Render free sleeps after 15 min without traffic |
| Deploy fails at "health check" | App didn't start: wrong `DATABASE_URL`, database unreachable | Logs: Flyway / connection errors. URL must start with `jdbc:postgresql://` and end with `?sslmode=verify-full&sslfactory=org.postgresql.ssl.DefaultJavaSSLFactory`. "doesn't check its certificate" in the log = `sslmode` is not `verify-full` |
| Sign-in with the banner password fails | Value has trailing spaces, or a deploy is still starting | Re-enter `DEMO_PASSWORD`, redeploy; wait for `Demo seed done` |
| Errors after ~3 weeks of the month | Neon's 100 CU-hours used up (the database is suspended until the next month) | Neon → *Usage*. Something is querying all the time: check nobody points a monitor at `/actuator/health` or `/readiness` |
| `OutOfMemoryError` in logs | A much bigger load than the demo's | Restart; the demo is sized for 512 MB (ReportMemoryTest). A paid instance is the real fix |
| Render "suspended" e-mail | Free plan abuse protection or usage limits | Read the e-mail; Koyeb + Neon is the backup host (ADR-007, option B) |
