# ADR-004: Store uploaded rows as JSONB (generic) vs typed tables

- **Status:** Accepted (2026-12-05, after the Session 3B measurement: `docs/spikes/S3B-results.md`)
- **Date:** 2026-12-05
- **Traces to:** US-04, NFR-01, BR-04, BR-11

## Context
Admins define their own templates (US-04), so columns are not known at compile time. The dashboard must load in
< 2 s for 13 sites × 24 months × ~3,000 rows/month ≈ 936,000 rows (NFR-01).

## Options considered
| Option | Pros | Cons |
|---|---|---|
| A. `data_row(upload_id, row_no, values jsonb)` + precomputed `kpi_value` (proposed) | Any template, no schema change per template; dashboard reads small precomputed KPI table | Ad-hoc queries on raw rows are slower; types checked by our validator, not the DB |
| B. One typed table per template, created at runtime (DDL) | Real column types and indexes | Runtime DDL is risky; migrations get messy; harder to test |
| C. EAV (`row_id, column, value` one row per cell) | Fully generic | Huge row counts (×columns), slow aggregates, painful queries |

## Decision
We will use **A**, because KPIs are precomputed on upload (BR-04), so the dashboard never touches raw rows.

**Evidence (936,000 rows, `EXPLAIN ANALYZE`, warm cache):** KPIs for one upload 13.4 ms (A) vs 2.5 ms (typed);
dashboard queries 0.3 ms for both (they read `kpi_value`); table size 187 MB (A) vs 106 MB (typed).
Typed is 2–5× faster on raw rows, but A stays ~750× under the upload budget (NFR-02) and the dashboard is
identical (NFR-01). Typed tables would need runtime DDL per template, which is the bigger risk.

## Consequences
- Positive: one schema for all templates; BR-11 (columns locked after first upload) keeps old rows consistent.
- Negative / risks: raw-row queries are 2–5× slower than typed columns; storage ~1.8× bigger.
- What would make us revisit this: 2.0 adds free-form raw-data exploration, or free-tier storage runs out.

## Learning notes (tutor mode)
Decide with numbers, not opinions: the measurement in Session 3 is what makes this a senior decision.
