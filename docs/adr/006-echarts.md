# ADR-006: Apache ECharts for dashboard charts

- **Status:** Accepted (2026-12-05)
- **Date:** 2026-12-05
- **Traces to:** US-10, NFR-03, Q-3

## Context
The dashboard needs a monthly trend chart and a 13-site comparison chart (US-10), in Arabic (RTL) and English.

## Options considered
| Option | Pros | Cons |
|---|---|---|
| A. Apache ECharts via `vue-echarts` (chosen) | Strong time-series and bar charts, RTL options, free (Apache 2.0) | Bigger bundle (import only the charts we use) |
| B. Chart.js | Small, simple API | Weaker time-series and RTL handling |
| C. D3 | Total control | Build every chart by hand; slow to develop |

## Decision
We will use **A**, importing only the line and bar charts plus needed components to keep the bundle small.

## Consequences
- Positive: good-looking charts quickly; RTL support for Arabic.
- Negative / risks: bundle size; the PDF uses different charts (JFreeChart SVG, ADR-005), so charts look similar but not identical.
- What would make us revisit this: Lighthouse performance under 85 because of chart size.

## Learning notes (tutor mode)
Tree-shaking means importing only the pieces you use, so the browser downloads less code.
