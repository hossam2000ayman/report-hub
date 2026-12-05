# ADR-005: PDF via Thymeleaf HTML → OpenHTMLtoPDF, charts as SVG

- **Status:** Accepted (2026-12-05, after the Session 3B spike: `docs/spikes/S3B-results.md`)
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
We will use **A**. The Session 3B spike rendered shaped Arabic text, an RTL table, mixed English and an SVG
chart with Arabic labels correctly. Rules found by the spike, applied in F6:
1. Wrap number + unit, codes and dates inside Arabic text in `<span dir="ltr">` (`24.6 °C` otherwise shows `C° 24.6`).
2. Post-process JFreeSVG output to integer `width`/`height` + `viewBox` (otherwise the chart is clipped).
3. Bundle an Arabic font with the app (Noto Naskh/Sans Arabic, OFL); never rely on OS fonts.

## Consequences
- Positive: one HTML template per report, reused for both languages with `dir="rtl"`; no extra service.
- Negative / risks: Batik (SVG support) adds weight to the jar; the CSS subset has no flexbox/grid.
- What would make us revisit this: reports need layouts the CSS subset can't do, or Batik's memory use is too high on the free tier (measure in F6).

## Learning notes (tutor mode)
Arabic letters change shape depending on their neighbors. A PDF library must do that "shaping" itself,
which is why we test it early.
