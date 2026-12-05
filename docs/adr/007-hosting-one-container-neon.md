# ADR-007: Host as one Docker container (Render) + Neon PostgreSQL

- **Status:** Accepted (2026-12-05)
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
