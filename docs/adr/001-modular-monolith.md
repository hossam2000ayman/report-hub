# ADR-001: Modular monolith verified by Spring Modulith

- **Status:** Accepted (2026-12-05)
- **Date:** 2026-12-05
- **Traces to:** G-4, NFR-01

## Context
One developer, a small client-sized product (13 sites, ~3,000 rows/site/month), free hosting with one small
container (~512 MB RAM). We still want clear boundaries so features don't tangle and the code reads well to clients.

## Options considered
| Option | Pros | Cons |
|---|---|---|
| A. Modular monolith + Spring Modulith (chosen) | One deployable, one DB transaction for upload → KPIs → alerts; boundaries checked by a test | Modules can still be broken by hand if the test is ignored |
| B. Plain layered monolith (controller/service/repository packages) | Simplest to start | Features leak into each other; no boundary checks; hard to split later |
| C. Microservices | Independent deploys and scaling | Several containers (not free), network calls, distributed transactions for one upload; huge overhead for one developer |

## Decision
We will use **A**: one Spring Boot app with modules `identity`, `sites`, `datasets`, `ingestion`, `analytics`,
`reporting`, `audit`, `shared`. Modules talk only through `application` services or events.
`ApplicationModules.of(ReportHubApplication.class).verify()` runs as a test in CI.

## Consequences
- Positive: one deploy, simple local run, real transactions (BR-02 all-or-nothing, BR-04 recalculation); boundaries proven by a test; Modulith can generate module docs.
- Negative / risks: everything scales together; one bad module can slow the whole app.
- What would make us revisit this: one module needs very different scaling (e.g., PDF rendering blocking uploads), or several teams work on it.

## Learning notes (tutor mode)
A monolith is not the problem; *tangled* code is. Modules give most of the design benefit of microservices,
and a test keeps the boundaries honest.
