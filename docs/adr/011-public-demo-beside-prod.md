# ADR-011: The public demo runs beside production on the same PC

- **Status:** Accepted
- **Date:** 2026-12-25
- **Traces to:** G-4 (deployed demo), NFR-06, success metric "a client gets a PDF in under 1 minute without help"

## Context
ADR-010 put a real production setup online: profile `prod`, no demo data, no demo accounts. A client who opens
that link sees a sign-in page and can go no further, so it can't be the link in a portfolio. The `demo` profile
(ADR-009) already has the data, the accounts on the sign-in page and the nightly reset. It only needs a place to run.

## Options considered
| Option | Pros | Cons |
|---|---|---|
| A (chosen): demo and production as two Compose projects on the PC; demo on port 443, production on 8443 | Clients get a working demo on the plain link; production stays real and separate | Two apps to run and update; one host name, so cookies need care |
| B: demo only | Simplest | No real production setup to show |
| C: production only | Nothing to add | Clients can't get in |

## Decision
We will use **A**: `infra/docker-compose.demo.yml` runs the demo on `127.0.0.1:8089` with its own database and volume.
Funnel publishes it on port 443 and production on 8443 (Funnel allows only 443, 8443 and 10000).

- **Different session cookie names.** Browsers share cookies between ports of a host. With one name, signing in to
  one app would replace the other's cookie. The demo uses `DEMO_SESSION`; production keeps `SESSION`.
- **1 GB of memory per app.** The image lets the JVM use 75 % of the container's memory, and without a limit that is
  75 % of everything Docker has, twice.
- **The demo admin stays private** (ADR-009): only the uploader and the viewer are advertised.

## Consequences
- Positive: the portfolio link works without asking for access; the demo can be wiped without touching production.
- Negative / risks: both are offline when the PC is; updates are done twice; if the PC is off at 03:00 the demo
  isn't reset until the next night.
- What would make us revisit this: the same as ADR-010 (a paying client or real users).

## Learning notes (tutor mode)
An *origin* includes the port, a *cookie* doesn't. `https://host` and `https://host:8443` can't read each other's
pages or `localStorage`, but the browser sends the cookies of one to the other.
