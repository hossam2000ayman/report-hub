# ADR-005: PDF via Thymeleaf HTML → OpenHTMLtoPDF, charts as SVG

- **Status:** Proposed. **Confirm after the Session 3 Arabic PDF spike.**
- **Date:** 2026-12-05
- **Traces to:** US-12, NFR-03

## Context
Reports must be bilingual with correct Arabic shaping and right-to-left layout, include the company logo
(US-17), KPI summary, charts and an outlier table (US-12), generated on demand on a small container.

## Options considered
| Option | Pros | Cons |
|---|---|---|
| A. Thymeleaf HTML/CSS → OpenHTMLtoPDF (maintained fork), ICU4J shaping, charts drawn as SVG with JFreeChart + JFreeSVG (proposed) | Templates are plain HTML/CSS; easy to style both languages; runs in-process | Arabic needs embedded fonts and shaping setup; CSS support is limited (no flexbox/grid) |
| B. JasperReports | Mature report designer, many output formats | Heavy designer tool; Arabic/RTL is harder; XML templates |
| C. Headless Chrome (Playwright/Puppeteer) printing HTML | Full modern CSS and real browser shaping | Needs a Chromium binary (~hundreds of MB RAM) – too heavy for a 512 MB free container |

## Decision
Proposed: **A**. A 1-hour spike in Session 3 must render an Arabic table + an SVG chart correctly; if it fails,
we switch to the fallback recorded in the spike notes.

## Consequences
- Positive: one HTML template per report, reused for both languages with `dir="rtl"`; no extra service.
- Negative / risks: Arabic shaping and font embedding are the riskiest part of P1 (risk #2).
- What would make us revisit this: the spike fails, or reports need complex layouts the CSS subset can't do.

## Learning notes (tutor mode)
Arabic letters change shape depending on their neighbors. A PDF library must do that "shaping" itself,
which is why we test it early.
