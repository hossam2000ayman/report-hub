# ADR-010: Production on one PC, published with Tailscale Funnel

- **Status:** Accepted (replaces the hosting choice of ADR-007 for now); ADR-011 adds the public demo beside it
- **Date:** 2026-12-24
- **Traces to:** G-4 (free to run), NFR-06, D1

## Context
ADR-007 chose Render's free plan with Neon. At the first deploy, Render asked for a card to verify the account,
even on the free plan, and the card was refused. The rule for this project is **no payment method at all**, with
no workarounds (no second accounts, no borrowed cards). The deployment also changes from the public demo to a
**real production setup** (profile `prod`: no demo data or accounts).

Hosts checked on their official pages on 2026-12-24:

| Host | No card? | Fits (Docker, ~450 MB) | Why not |
|---|---|---|---|
| Render free | ✗ (asked at deploy) | ✓ | card |
| Hugging Face Spaces | ✗ for Docker (PRO) | ✓ | paid plan |
| Fly.io, Northflank, Google Cloud Run | ✗ | ✓ | card |
| Koyeb, Choreo | — | ✗ | no free compute |
| Back4app Containers | ✓ | ✗ (256 MB) | too small for the JVM |
| Zeabur free | ✓ | ? (RAM not published, always sleeps) | unknown fit |
| Railway free | ✓ | ✓ (0.5 GB, $5 a month of usage) | not open source; stops when the $5 runs out |
| **Own PC + Tailscale Funnel** | ✓ | ✓ | online only while the PC is on |

## Options considered
| Option | Pros | Cons |
|---|---|---|
| A (chosen): the project's Docker Compose on the owner's PC + Tailscale Funnel | Free with no card; open-source client; stable `https://<pc>.<tailnet>.ts.net` URL with automatic HTTPS; same image as CI; plenty of memory | Online only while the PC is on and awake; Tailscale's free plan is for non-commercial use; backups are manual; no SLA |
| B: Railway free + Neon | Hosted, online when the PC is off | $5 a month cap (stops when used up), sleeps when idle, no region choice, not open source |
| C: Coolify / Dokploy on the PC | Web dashboard, deploy from GitHub | A whole platform to install and run for one app; still needs Funnel and the PC |

## Decision
We will use **A**: `infra/docker-compose.prod.yml` runs the app (profile `prod`) and PostgreSQL 17 on the PC, and
Tailscale Funnel publishes the app's port to the internet over HTTPS.

- PostgreSQL has **no published port**; the app listens on `127.0.0.1:8088` only, so the one way in from outside
  is Funnel. A separate Compose project and volume keep production data apart from development.
- The database host `postgres` is a single-label name on the Compose network, which `DatabaseTlsGuard` treats
  as local (no TLS needed inside the machine).
- The first admin comes from `ADMIN_EMAIL` / `ADMIN_INITIAL_PASSWORD` (D-2), must change the password at first
  sign-in, and the initial password is removed afterwards.
- Neon is no longer used.

## Consequences
- Positive: free with no payment method; real production profile; same Docker image CI builds; full control.
- Negative / risks: availability depends on the PC (power, sleep, Windows updates); backups are a manual
  `pg_dump` (runbook); a home connection's upload speed limits large PDFs; not for commercial use under
  Tailscale's free plan.
- What would make us revisit this: a paying client or real users who need it online all the time. Then move
  the same image to a paid host (Railway Hobby, Render, Fly.io) with a managed database and scheduled backups.

## Learning notes (tutor mode)
"Free" hosting usually means "free if you show a card". When no card is the rule, the cheapest reliable server
is the one you already own, and a tunnel (Funnel) replaces the public IP, firewall and certificate work.
