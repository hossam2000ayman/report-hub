# Spec F7 — Thresholds & alerts

- **Release:** 1.0     **Status:** Approved (2026-12-18; decisions approved in advance as recommended)
- **Traces to:** G-3 · US-13, US-14 · BR-04, BR-05, BR-06, BR-09, BR-12 · NFR-03 · S-08 (and S-02, S-03 badges)
- **Sources:** business doc v0.2 §5 F7, data-model (`kpi_threshold`, `kpi_value.severity`, decision "no alert table"),
  api-conventions, `api/openapi.yaml` (thresholds), backlog F7.1–F7.2
- **Depends on:** F4.3a (`Severity` rule, `kpi_value`), F3 (`kpi_threshold` table, template row lock), F5.3 (dashboard
  panels that show alerts)

## 1. Goal
An admin sets a warning and a critical limit for any KPI; every stored month is re-marked at once, and everyone sees
the breaches as badges on the dashboard and in a list right after an upload.

## 2. User stories & acceptance criteria

### Stories (from the business doc)
- **US-13** As an admin, I set thresholds per KPI (e.g., temperature > 30 °C = warning, > 35 = critical). Changing a
  threshold recalculates severity and alerts for all stored months (BR-12).
- **US-14** As a viewer, I see alert badges on the dashboard and in a list after each upload that breaks a threshold.

The business doc has no Gherkin for F7; everything below is added in this spec.

### Gherkin
```gherkin
Feature: Set a threshold (US-13, BR-12)

  Scenario: New threshold re-marks every stored month
    Given "Avg temperature" has no threshold and 312 stored site-months
    When the admin sets ABOVE warning 30, critical 35
    Then every stored kpi_value of that KPI gets its severity again in the same transaction
    And the response says how many site-months are now WARNING and CRITICAL
    And "THRESHOLD_UPDATED" is audited with old and new values (D-4)

  Scenario: Boundaries are inclusive (BR-06)
    Given ABOVE warning 30, critical 35
    Then 29.9 is OK, 30.0 is WARNING, 34.9 is WARNING, 35.0 is CRITICAL

  Scenario: "Too low" KPIs
    Given "Avg humidity" has BELOW warning 40, critical 30
    Then 41 is OK, 40 is WARNING, 30 is CRITICAL

  Scenario: Limits in the wrong order
    When the admin sets ABOVE warning 35, critical 30
    Then 400 "VALIDATION_FAILED" with "WRONG_ORDER" on "criticalValue"

  Scenario: Remove a threshold
    When the admin removes the threshold of "Avg temperature"
    Then every stored month of that KPI is OK again (D-1)

  Scenario: Threshold change and an upload at the same moment
    When a threshold change and an upload for the same template arrive together
    Then they run one after the other (template row lock), and the new upload's KPIs use the newest threshold

Feature: Alerts (US-14, BR-06)

  Scenario: Upload result lists its alerts
    When sara uploads WH-07 / Climate / 2026-07 with an average of 36.2 °C
    Then the 201 response lists the alert "Avg temperature, WH-07, 2026-07, 36.2, CRITICAL"
    And the upload page shows it with a CRITICAL badge

  Scenario: Re-upload replaces the month's alerts (BR-06, BR-04)
    Given WH-07 / 2026-07 had a CRITICAL alert
    When a corrected file with an average of 28 °C replaces it
    Then that month has no alert any more

  Scenario: Badges on the dashboard
    Then KPI cards, trend points, site bars and the alerts panel show the severity with colour, icon and text

  Scenario Outline: Who may read and change thresholds
    When <who> calls <endpoint>
    Then the answer is <status>
    Examples:
      | who       | endpoint                            | status |
      | anonymous | GET /api/thresholds?templateId=1    | 401    |
      | VIEWER    | GET /api/thresholds?templateId=1    | 200    |
      | UPLOADER  | PUT /api/thresholds/5               | 403    |
      | VIEWER    | DELETE /api/thresholds/5            | 403    |
      | ADMIN     | PUT /api/thresholds/5               | 200    |
```

### Other edge cases covered
| Case | Behaviour |
|---|---|
| `warningValue == criticalValue` | 400 `WRONG_ORDER` (the warning band would be empty; set only what's meant, D-2) |
| Only a critical limit wanted | Not in 1.0: both values are required (contract); set warning just below critical |
| Threshold for a KPI that doesn't exist | 404 `NOT_FOUND` |
| Same threshold saved again | 200, no recalculation and no audit entry |
| Removing a threshold that doesn't exist | 204 (idempotent), nothing to recalculate |
| KPI removed from its template (F3 D-2) | Its threshold and values go with it (`on delete cascade`) |
| KPI with no stored values yet | Saved; recalculation updates 0 rows |
| Values far outside the KPI's normal range (e.g. 1,000 for a %) | Allowed: the admin knows the KPI; no unit-based range check |
| Rolled-up values on cards (F5) | Use the same `Severity.of` on the rolled-up value |
| Thresholds for a template the viewer can't otherwise use | Visible: thresholds hold no site data |

## 3. Business rules

| Rule | Where it is enforced |
|---|---|
| **BR-06** severity | `analytics.domain.Severity.of(value, threshold)` (written in F4.3a): `ABOVE`: value ≥ critical → CRITICAL, else value ≥ warning → WARNING, else OK; `BELOW` mirrored (≤). Input rule: ABOVE needs warning < critical, BELOW needs warning > critical (`ThresholdRule.validate`, pure). |
| **BR-12** recalculation | `analytics.application.ThresholdService.set/remove`: lock the template row (`TemplateLocks.lockForChange`, F3), save the threshold, then **one** `update kpi_value set severity = case … end where kpi_id = :id` in the same transaction; counts returned. Remove → `severity = 'OK'`. |
| **BR-04 / BR-06** alerts after re-upload | Already true: `kpi_value` holds only the active upload's KPIs and is replaced on re-upload (F4); an alert *is* a `kpi_value` with severity ≠ OK (data-model decision 1). |
| **BR-05** | Alerts in the dashboard and upload results are already filtered by site (F4, F5). |
| **BR-09** (extended, D-4) | `THRESHOLD_UPDATED` / `THRESHOLD_REMOVED` with old and new values. |
| Module ownership (F3 open point) | `analytics` owns `kpi_threshold` (it's about severity); it checks the KPI through `datasets.application.TemplateQueries` (D-3). |
| Race with uploads | Threshold changes and uploads both lock the template row first, so an upload never stores a severity from a threshold that is being replaced. |

## 4. UX

### S-08 Thresholds (`/thresholds`, every signed-in role can view; only ADMIN can edit)
- Template picker, then a table: KPI name, unit, direction (Above / Below), warning, critical, and for admins Edit /
  Remove. A short explanation above the table: "Warning from {warning}, critical from {critical}".
- Edit dialog: direction, warning, critical; live sentence "Warning when Avg temperature ≥ 30 °C, critical when ≥ 35 °C";
  client checks the order. After save: toast "Recalculated: 41 warnings, 7 critical."
- Remove asks for confirmation: "All stored months of this KPI become OK."
- States: loading · empty ("This template has no KPIs") · error banner · data.

### Badges (shared component `SeverityTag`, used on S-02 and S-03)
- OK: neutral, no badge on cards; WARNING: amber + warning icon + "Warning"; CRITICAL: red + error icon + "Critical".
  Never colour alone (accessibility); contrast checked in H4.
- S-03 upload result: list of the upload's alerts (KPI, value, severity) under the success message.

### RTL notes
Value + unit and the limit numbers are `dir="ltr"` inside Arabic sentences; "≥ / ≤" stay with their number.

### Copy (en / ar)
| Key | English | العربية |
|---|---|---|
| `thresholds.title` | Thresholds | الحدود |
| `thresholds.direction.ABOVE` / `BELOW` | Too high (above) / Too low (below) | مرتفع (أعلى من) / منخفض (أقل من) |
| `thresholds.warning` / `thresholds.critical` | Warning from / Critical from | تحذير من / حرج من |
| `thresholds.sentenceAbove` | Warning when {kpi} ≥ {warning}, critical when ≥ {critical} | تحذير عندما {kpi} ≥ {warning}، وحرج عندما ≥ {critical} |
| `thresholds.recalculated` | Recalculated: {warnings} warnings, {critical} critical. | تمت إعادة الحساب: {warnings} تحذير، {critical} حرج. |
| `thresholds.removeConfirm` | All stored months of this KPI become OK. | ستصبح كل الأشهر المخزنة لهذا المؤشر طبيعية. |
| `fieldErrors.WRONG_ORDER` | Critical must be beyond warning in the chosen direction. | يجب أن يتجاوز الحد الحرج حد التحذير في الاتجاه المختار. |
| `upload.alerts` | This upload breaks {count} thresholds: | هذا الملف يتجاوز {count} من الحدود: |

## 5. API changes (update `api/openapi.yaml` first, then `pnpm -C frontend gen:api`)

| Change | Why |
|---|---|
| `GET /thresholds`: add `400` (missing templateId), `404` (template) | Validation |
| `PUT /thresholds/{kpiId}`: add `401`; response adds `recalculated: { warning, critical }` | BR-12 feedback in the UI |
| **New** `DELETE /thresholds/{kpiId}` → `204` (ADMIN), `401/403/404` | Remove a threshold (D-1) |
| `api-conventions.md`: field code `WRONG_ORDER`; the "no DELETE" rule reworded to "records with history are deactivated, never deleted; settings like thresholds can be removed" | D-1 |

Role matrix: `GET /thresholds` → anonymous 401, every role 200; `PUT`/`DELETE /thresholds/{kpiId}` → ADMIN only.

## 6. Data changes
None: `kpi_threshold` exists (V5, F3) and `kpi_value.severity` (V7, F4). The demo seed (F5.2) already inserts thresholds.

## 7. Tasks (each ≤ 1 PR, < 400 lines; backlog IDs)

- [ ] **F7.1** `ThresholdRule` (pure), `ThresholdService` (set / remove / list, template row lock, one-statement
  recalculation, audit), `GET/PUT/DELETE /api/thresholds`, contract update. Unit + integration + role-matrix tests.
- [ ] **F7.2** Frontend: S-08 page + edit/remove dialogs; shared `SeverityTag` used on S-02 and S-03; upload-result
  alert list; AR/EN. Vitest.

Order: F7.1 → F7.2.

## 8. Test plan

| Level | Tests (names carry IDs) |
|---|---|
| **Unit (domain, no Spring)** | `BR06_aboveBoundariesInclusive`, `BR06_belowBoundariesInclusive`, `BR06_noThresholdIsOk` (from F4.3a), `US13_aboveNeedsWarningBelowCritical`, `US13_belowNeedsWarningAboveCritical`, `US13_equalValuesRejected` |
| **Integration (Testcontainers PostgreSQL)** | `BR12_setThresholdRemarksAllStoredMonths_countsReturned`, `BR12_removeThresholdMakesAllOk`, `BR12_sameThresholdAgainIsNoOp`, `BR06_reuploadReplacesMonthAlerts`, `US14_uploadResultListsItsAlerts`, `BR12_thresholdChangeAndUploadAreSerialized` (two transactions), `BR09_thresholdChangesAudited` |
| **Security** | Role matrix rows for the three threshold endpoints; CSRF on `PUT` and `DELETE` |
| **Frontend (Vitest)** | dialog sentence follows direction; client rejects wrong order; recalculated toast; `SeverityTag` renders text + icon; viewers see no Edit/Remove |
| **Manual (DoD)** | Set and remove thresholds on demo data and watch the dashboard badges change, in Arabic and English |

## 9. Learning goals (easy mode)
- **Tech I'll learn:** a set-based SQL `UPDATE … CASE` instead of a loop; inclusive boundaries and how to test them;
  accessible status badges (not colour alone).
- **The part I'll write myself:** optional in P1. Good candidate: the boundary tests for `Severity.of`.

## 10. Decisions (approved in advance as recommended, 2026-12-18; change any by telling me)

| ID | Question | Decision (one-line reason) | Alternative not taken |
|---|---|---|---|
| **D-1** | How does an admin remove a threshold? The conventions say "no DELETE in 1.0". | **Add `DELETE /thresholds/{kpiId}` and reword the rule: records with history are deactivated; settings can be removed:** a threshold is a setting, and the old rule was about history. | `PUT` with `threshold: null` (bends the input schema) |
| **D-2** | May warning equal critical? | **No, strict order:** an empty warning band is almost always a typo. | Allow it (means "critical only") |
| **D-3** | Which module owns `kpi_threshold` (F3 left it open)? | **`analytics`:** severity lives there, and it already depends on `datasets` for KPI facts. | `datasets` (thresholds API would sit far from the severity rule) |
| **D-4** | BR-09 doesn't list thresholds. Audit them? | **Yes** (same reason as F2 D-6): one line, and "who changed this limit?" matters when alerts appear. | Skip |
