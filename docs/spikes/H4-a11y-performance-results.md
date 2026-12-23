# H4: accessibility, RTL and performance results

Date: 2026-12-23 · Branch `feat/H4-a11y-performance` · Success metric (business doc §8): Lighthouse
performance ≥ 85 on the dashboard.

## How it was measured

- **Image:** the production Docker image (`docker compose --profile app`), profile `demo`, on the seeded demo
  database (13 warehouses + 5 branches × 24 months, 96 readings a day).
- **Lighthouse 12, mobile preset** (Moto G-class CPU ×4 slow-down, slow 4G), **signed in** as the demo
  uploader: a headless Chrome signs in through the real form and Lighthouse attaches to it over the
  debugging port (`--disable-storage-reset`), so the pages measured are the real screens and not the
  sign-in redirect.
- **axe-core** (`@axe-core/playwright`) in the E2E suite: WCAG 2.0/2.1 A and AA rules, English **and Arabic**
  (RTL), on sign-in, dashboard, upload, templates, thresholds and reports. A serious or critical finding
  fails the build.

## Results (mobile)

| Page | Performance before → after | Accessibility | Best practices | LCP | TBT |
|---|---|---|---|---|---|
| Dashboard | 66 → **85** | 100 | 100 | 1.2 s | 581 ms |
| Upload | 81 → **94** | 100 | 100 | 2.0 s | 157 ms |
| Reports | 90 → **99** | 100 | 100 | 1.5 s | 88 ms |
| Thresholds | 89 → **95** | 100 | 100 | 1.6 s | 64 ms |
| Sign-in | 94 | 100 (88 before) | 100 | | |

Desktop scores were 93–98 before the changes. Lighthouse varies by a few points between runs; the
dashboard sits right at the target because ECharts still costs ~0.6 s of main-thread time once it loads.

## What changed

| Problem found | Fix |
|---|---|
| Responses were sent uncompressed (main JS 430 KB) | `server.compression` for HTML, CSS, JS, JSON, problem+json, SVG (main JS now 121 KB gzip) |
| Hashed assets re-validated on every visit | `/assets/**` served with `Cache-Control: max-age=1 year, public, immutable`; `index.html` stays `no-cache` |
| ECharts (189 KB gzip) delayed the dashboard numbers | Charts loaded as an async component after the cards and panels render (LCP 4.5 s → 1.2 s) |
| Aura primary button (emerald-500 under white text) ≈ 2.5:1 | Primary is emerald-700 (≈ 5.5:1, WCAG AA) |
| Message text (600 step on a 50 background) and unselected SelectButton text below 4.5:1 | 800 steps for messages, surface-600 for toggle text |
| PrimeVue `Password` toggle icon had no name and no keyboard focus | Own `PasswordInput`: a real button with `aria-label` (show/hide, AR/EN) and `aria-pressed` |

## Found on the way (demo mode, H3)

Rotating `DEMO_PASSWORD` on an already-seeded demo left the uploader and viewer on the old password while
the sign-in banner showed the new one, so sign-in failed until the nightly reset. The seeder now sets
both public accounts to the configured password at every start-up, as it already did for the admin
(`DemoSeederTests.H4_publicAccountsAlwaysTakeTheAdvertisedPassword`).

## Known and accepted

- The dashboard's ECharts chunk is the largest piece of the app; a lighter chart library or server-drawn
  SVG would gain more, but would mean a second chart stack next to the PDF's. Not worth it for 1.0.
- `GET /api/me` answers 401 on the sign-in page by design (it also bootstraps the CSRF cookie); Lighthouse
  logs it as a console error but best practices stays 100.
