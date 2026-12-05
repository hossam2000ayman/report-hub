# ADR-004: Store uploaded rows as JSONB (generic) vs typed tables

- **Status:** Proposed. **Final decision after the Session 3 measurement (approach duel).**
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
Proposed: **A**, because KPIs are precomputed on upload (BR-04), so the dashboard rarely touches raw rows.
**To confirm in Session 3:** load ~1M seeded rows, measure KPI recalculation and dashboard queries with
`EXPLAIN ANALYZE` for A vs a typed table for the Climate template, then mark this ADR Accepted or change it.

## Consequences
- Positive: one schema for all templates; BR-11 (columns locked after first upload) keeps old rows consistent.
- Negative / risks: if users later want ad-hoc queries on raw rows, JSONB will be slower than columns.
- What would make us revisit this: the measurement fails NFR-01, or 2.0 adds free-form raw-data exploration.

## Learning notes (tutor mode)
Decide with numbers, not opinions: the measurement in Session 3 is what makes this a senior decision.
