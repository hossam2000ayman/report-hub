# ADR-012: Host the public demo on SnapDeploy + Neon

- **Status:** Accepted, live since 2026-12-26 (the PC demo of ADR-011 stays as the backup)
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

## On the real host (2026-12-26)
| Measure | Heap 75 % (rehearsed) | Heap 160 MB | Heap 112 MB (**in use**) |
|---|---|---|---|
| App start | 121 s | 48 s | 48 s |
| PDFs in a row before the app was killed | 0, then 1 | 2, twice | not killed in 11 |
| First / later Arabic PDF, whole visit / click to file | 49 s / – | 21 s / 6 s | 20 s / 6–7 s |

Wake-up from sleep, measured from the first request: **106 s**.
SnapDeploy shows a waiting page meanwhile, then opens the demo by itself.

**Finding: the rehearsal passed, the host killed the app.** The app vanished in the middle of a PDF with no Java error, and
every page answered 502 until a new container started. Local copies with the same 512 MB survived, but the host reported
about 115 MB more for the same state. Only memory settings were changed and the crashes stopped, so memory is almost certainly the cause;
SnapDeploy shows no reason of its own. The settings in use:
`-Xmx112m -XX:+UseSerialGC -XX:TieredStopAtLevel=1 -Xss512k -XX:+UseCompactObjectHeaders` and `SERVER_TOMCAT_THREADS_MAX=10`.
`TieredStopAtLevel=1` keeps only Java's quick compiler: less memory, and a faster start on a quarter of a CPU.
A CSV with the maximum 50,000 rows still uploads with this heap (local copy, 4.4 s); a 10 MB Excel file wasn't tried.

## Consequences
- Positive: the demo no longer depends on the PC; the image can move to any other host.
- Negative / risks: the first visitor waits (106 s measured); over 100 requests a minute from
  one address are blocked for 10 minutes; the demo stops if the 100 hours run out; the provider may
  change its free plan. The PC demo is the fallback.
- What would make us revisit this: a card request, a changed free plan, or a paying client.

## Learning notes (tutor mode)
A virtual thread normally lets go of its real thread while it waits. During class loading it can't: it is *pinned*. With
20 real threads one pinned thread is harmless; with one it stops the whole app. Tests on a big PC never show this, so
rehearse with the limits of the real host.
