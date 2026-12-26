# ADR-012: Host the public demo on SnapDeploy + Neon

- **Status:** Accepted (the PC demo of ADR-011 stays until the hosted one passes its checks)
- **Date:** 2026-12-26
- **Traces to:** G-4 (deployed demo), NFR-06

## Context
The demo runs on the owner's PC (ADR-011), so clients can't open it when the PC is off. A host must be free and must not
ask for a payment card. Production stays on the PC; only made-up data leaves it.

## Options considered
| Option | Pros | Cons |
|---|---|---|
| A (chosen): SnapDeploy (container) + Neon (PostgreSQL) | Both say no card is needed; one image as in ADR-007; Neon uses port 5432 | 512 MB and 0.25 CPU; sleeps after 15 minutes; 100 running hours a month; SnapDeploy is a small, new company |
| B: SnapDeploy + Aiven | No card either | Can't connect: SnapDeploy allows outgoing ports 1–27017 and Aiven uses random high ports |
| C: stay on the PC only | Nothing to add | Offline with the PC |

## Decision
We will use **A**. GitHub Actions builds the image by hand-started workflow and publishes it to `ghcr.io`; SnapDeploy
pulls it by name, so it never gets access to the GitHub account.

- **`SPRING_THREADS_VIRTUAL_ENABLED=false` on this host.** See the finding below. Without it the demo stops answering.
- **Reset at start-up.** A sleeping host misses the 03:00 reset, so `DemoReset` also runs at start-up when the data is
  more than a day old, before the web server opens.

## Rehearsal (2026-12-26, this PC, container limited to 512 MB and 0.25 CPU, 24 readings a day)
| Measure | Result | Limit |
|---|---|---|
| First start, empty database | answers after 59 s, seeded after 90 s | 5 min |
| Wake-up with data | 54–57 s | 5 min |
| Peak memory (E2E / PDF with 420 requests at once) | 359 MB / 414 MB | 512 MB |
| Arabic PDF, 13 warehouses | 2.4–3.8 s | 1 min (success metric) |
| Requests in a visit to every main screen | 41 | 100 a minute |
| Database size | 48 MB | 1 GB |

The database ran on the same PC, so real numbers with Neon will be slower.

**Finding: with virtual threads the app hung for good.** Java runs virtual threads on as many real threads as there are
CPUs, and this container has one. That thread, creating the first PDF, waited inside class loading for the jar file's
lock and could not be lent to another virtual thread, so nothing else ran, health check included. Under the same load
2 of 2 containers with virtual threads hung and 2 of 2 without them answered every request. The PC has 20 CPUs, so
production and the PC demo keep virtual threads.

## Consequences
- Positive: the demo no longer depends on the PC; the image can move to any other host.
- Negative / risks: the first visitor waits about a minute; the demo stops if the 100 hours run out; the provider may
  change its free plan. The PC demo is the fallback.
- What would make us revisit this: a card request, a changed free plan, or a paying client.

## Learning notes (tutor mode)
A virtual thread normally lets go of its real thread while it waits. During class loading it can't: it is *pinned*. With
20 real threads one pinned thread is harmless; with one it stops the whole app. Tests on a big PC never show this, so
rehearse with the limits of the real host.
