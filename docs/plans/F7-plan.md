# Plan F7: thresholds & alerts

- **Date:** 2026-12-23 · **Status:** Autopilot (plans by Claude, reviewed once at the end, before D1)
- **Spec:** `docs/specs/F7-thresholds-and-alerts.md` (Approved, D-1…D-4) · **Backlog:** F7.1, F7.2 (≈ 9 h)
- **Branches:** stacked on `feat/F5.3b-dashboard-charts`: `feat/F7.1-thresholds-api` → `feat/F7.2-thresholds-screen`
- **Production rules:** the template row lock serialises threshold changes with uploads (no severity from a
  limit being replaced); recalculation is one set-based `UPDATE … CASE` in the same transaction; admin-only
  endpoints are refused at the URL level too (`AdminEndpoints`); bounded inputs.

## F7.1: thresholds API (`analytics`)

| Type | Job |
|---|---|
| `domain.ThresholdRule` | pure: direction required (`REQUIRED` / `INVALID`), both values required, at most 15 integer digits (`INVALID`), ABOVE needs warning < critical, BELOW warning > critical, equal refused (`WRONG_ORDER` on `criticalValue`, D-2) |
| `domain.ThresholdRepository` + `infra.JdbcThresholdRepository` | find / save (upsert) / delete one KPI's threshold; `remark(kpiId, threshold)`: `with u as (update kpi_value set severity = case … end where kpi_id = ? returning severity) select count(*) filter (…)`, one statement that also returns the counts; `counts(kpiId)` for a no-op save |
| `datasets.TemplateQueries.templateOfKpi(kpiId)` | which template a KPI belongs to (404 if none), so the service can take that template's row lock (D-3: analytics owns the table, datasets owns the KPI) |
| `application.ThresholdService` | `list(templateId)`, `set(actor, kpiId, input)`, `remove(actor, kpiId)`: lock the template row (`TemplateLocks.lockForChange`), re-read the KPI under the lock, save, re-mark, audit `THRESHOLD_UPDATED` / `THRESHOLD_REMOVED` with old and new (D-4); same values again → 200, no re-mark, no audit; removing a missing threshold → 204, nothing else |
| `api.ThresholdController` | `GET /api/thresholds?templateId` (any role), `PUT /api/thresholds/{kpiId}` → `KpiThreshold` + `recalculated {warning, critical}`, `DELETE /api/thresholds/{kpiId}` → 204 (ADMIN; both added to `AdminEndpoints`) |

The demo seeder switches from SQL inserts to `ThresholdService.set` (as F5.2 promised). Contract and conventions
per spec §5 (`WRONG_ORDER`; "no DELETE" rule reworded: settings may be removed, records with history are not).

Tests: unit `ThresholdRuleTest` (+ the existing `BR06_*` severity boundaries); integration `ThresholdTests`
(re-mark counts, remove → OK, same again no-op + no audit, upload result lists alerts, re-upload replaces the
month's alert, threshold change and upload serialised with two transactions, audit), role matrix + CSRF on PUT and
DELETE.

## F7.2: thresholds screen S-08 + badges
`/thresholds` for every role (Edit / Remove for admins only): template picker, table (KPI, unit, direction,
warning, critical), edit dialog with the live sentence ("Warning when Avg temperature ≥ 30 °C, critical when ≥ 35 °C"),
client order check, toast "Recalculated: 41 warnings, 7 critical.", remove confirmation. `SeverityTag` (from F5.3a)
on the S-03 upload result list, which now shows KPI names and units instead of codes. AR/EN; Vitest.
