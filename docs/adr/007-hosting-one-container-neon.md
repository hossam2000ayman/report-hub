# ADR-007: Host as one Docker container (Render) + Neon PostgreSQL

- **Status:** Superseded by ADR-010 (2026-12-24): Render asked for a card at the first deploy
- **Date:** 2026-12-05
- **Traces to:** G-4, NFR-01, NFR-06

## Context
The demo must be live on a public URL at zero cost. The app is one container (ADR-001, ADR-002) plus PostgreSQL.

## Options considered
| Option | Pros | Cons |
|---|---|---|
| A. Render free web service (Docker) + Neon free Postgres (chosen) | Deploy from GitHub; health checks; Neon gives real Postgres that doesn't expire | Render free sleeps after ~15 min idle (first request ~30–60 s); ~512 MB RAM |
| B. Koyeb free instance + Neon | Similar simplicity | Similar limits; backup option |
| C. Oracle Cloud Always Free VM + Docker Compose | Always on, more RAM | We manage the server, HTTPS and updates; card needed at signup |

## Decision
We will use **A**, with **B** as backup. JVM flag `-XX:MaxRAMPercentage=75`; health check `/actuator/health`;
UptimeRobot pings to reduce sleep; a "waking up" screen; the README explains the first-load delay.

## Consequences
- Positive: free, simple, deploys on merge to `main`.
- Negative / risks: cold starts; tight memory (why POI streaming is required, risk #1).
- What would make us revisit this: a paying client, always-on needs, or memory limits we can't fit.

## Learning notes (tutor mode)
Free hosting shapes the architecture: small memory is the reason for streaming parsing and one container.

## Update 2026-12-24 (D1): what the free tiers changed
Checked before the first deploy (Render free: 0.1 CPU, 512 MB, sleeps after 15 min, 750 h a month; Neon free:
100 CU-hours a month, scale to zero after 5 min idle, can't be turned off).

- **Neon's quota is the tight one.** At 0.25 CU the database can be awake ~400 h a month, not 744. Anything
  that queries it every few minutes keeps it awake all month, so:
  - Render's health check and UptimeRobot use **`/actuator/health/liveness`**, which never touches the
    database (replaces `/actuator/health` above). Readiness includes the database, for diagnosis only.
  - Spring Session's expired-session cleanup runs **hourly**, not every minute (Spring Boot's default).
  - Both are guarded by `HealthProbeTests`.
- **No "waking up" screen:** UptimeRobot keeps the one free service awake (744 h fits in 750 h), and while
  Render starts a sleeping service our code isn't running yet, so it couldn't show one anyway.
- **Smaller demo seed:** 24 readings a day (~48 MB) instead of 96 (~160 MB): ~70 s on Render's CPU.
- **Serial GC** (`-XX:+UseSerialGC`) for one small CPU and a 384 MB heap.
- **TLS to Neon with certificate check:** `sslmode=verify-full` with the JVM's CA list; Neon's pasted
  `sslmode=require` would encrypt but trust any certificate, so `DatabaseTlsGuard` refuses it at start-up.
- **Deploys only after CI passes** (`autoDeployTrigger: checksPass` in `render.yaml`); secrets only in Render.
- Measured with the same limits locally (512 MB, 0.1 CPU): up in ~2.5 min, peak ~350 MB, E2E 6/6.
- Operations: `docs/runbook.md`.

## Update 2026-12-24: superseded by ADR-010
At the first deploy Render required a card to verify the account, even on the free plan, and the project's rule
is no payment method at all. Production now runs on the owner's PC with Docker Compose and Tailscale Funnel
(ADR-010). What this ADR established still holds: one container, the liveness probe, hourly session cleanup,
`verify-full` TLS for any remote database, the memory sizing.
