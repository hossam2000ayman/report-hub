# ReportHub

[![CI](https://github.com/hossam2000ayman/report-hub/actions/workflows/ci.yml/badge.svg)](https://github.com/hossam2000ayman/report-hub/actions/workflows/ci.yml)
[![License: MIT](https://img.shields.io/badge/License-MIT-green.svg)](LICENSE)

**Monthly Excel files in, a live dashboard and Arabic/English PDF reports out.**

### ▶ [Try the live demo](https://reporthub-demo-0ea9b.containers.snapdeploy.app)

Click **Sign in as Viewer** (all 13 warehouses) or **Sign in as Uploader** (one site); no password to type.
The demo sleeps when nobody uses it, so the first visit can take about two minutes to open. Its data resets every day.
If it doesn't open, try the [backup demo](https://reporthub.tail2a0494.ts.net), which is online while my PC is on.

![ReportHub in 26 seconds: a refused file, the corrected upload, the dashboard and the PDF report](docs/images/demo.gif)

The full-speed video and sample PDF reports are in the [latest release](https://github.com/hossam2000ayman/report-hub/releases/latest).

## The problem

Many companies run on Excel. Every month someone collects a spreadsheet from each site, copies the numbers into a
master file, builds charts by hand and emails a PDF. It takes days, and nobody fully trusts the result.

## The solution

1. Each site supervisor uploads the monthly `.xlsx` or `.csv` file.
2. Every row is checked against a template. One mistake refuses the whole file, and every error is listed with its row.
3. KPIs are calculated from the stored rows, and values over a limit raise alerts.
4. Managers open a dashboard and export a PDF report in Arabic or English.

The demo company monitors temperature and humidity in 13 warehouses. A second dataset, monthly branch sales, shows
that templates work for any table.

| Dashboard | Arabic, right to left |
|---|---|
| ![Dashboard with KPI cards, monthly trend and site comparison](docs/images/dashboard-en.png) | ![The same dashboard in Arabic](docs/images/dashboard-ar.png) |

| A file with mistakes is refused | PDF report in Arabic |
|---|---|
| ![Upload screen listing each error with its row, column and value](docs/images/upload-errors-en.png) | ![First page of the Arabic PDF report](docs/images/report-pdf-ar.png) |

## Features

- **Upload and validation:** all-or-nothing, up to 10 MB or 50,000 rows, read as a stream. Replaced files stay in history.
- **Templates:** define columns, rules and KPIs per dataset, and download an empty Excel file to fill in.
- **Dashboard:** KPI cards, monthly trend, site comparison, alerts and missing uploads. Filters are kept in the URL.
- **Thresholds:** warning and critical limits per KPI. A change re-marks all stored months.
- **PDF reports:** Arabic and English, with charts and correct right-to-left text.
- **Roles:** admin, uploader and viewer. The server checks role and site access on every request.
- **Demo mode:** seeded data, one-click sign-in and a nightly reset.

## Stack

| Part | Technology |
|---|---|
| Backend | Java 25, Spring Boot 4, Spring Security, Spring Modulith, Flyway, Apache POI |
| Frontend | Vue 3, TypeScript, Pinia, PrimeVue, Tailwind CSS, Apache ECharts |
| Database | PostgreSQL 17 |
| PDF | Thymeleaf, OpenHTMLtoPDF, JFreeChart |
| Delivery | Docker Compose, GitHub Actions, Tailscale Funnel |

The Vue app is built into the Spring Boot jar, so one container serves both. The backend is a modular monolith, and a
test fails the build if a module reaches into another one.

## Run it

You need Docker with Compose. From the repository root:

```bash
cp infra/.env.example infra/.env      # then set DB_PASSWORD in infra/.env
APP_PROFILE=demo DEMO_PASSWORD=choose-10-or-more docker compose -f infra/docker-compose.yml --profile app up --build
```

In PowerShell, set the two variables first: `$env:APP_PROFILE='demo'; $env:DEMO_PASSWORD='choose-10-or-more'`.

Open <http://localhost:8080> and use the one-click sign-in. The first build downloads its dependencies and takes a few
minutes; the first start also creates the sample data. Development commands are in [CLAUDE.md](CLAUDE.md), and running
it for real use is in the [runbook](docs/runbook.md).

## Tests and measured results

Every pull request runs backend tests on a real PostgreSQL, frontend tests, an API contract check, and browser tests
against the real Docker image, including accessibility checks in both languages.

| Measured | Result |
|---|---|
| Dashboard query on 911,810 rows | 8 ms median |
| 9.4 MB Excel file, 50,000 rows, 384 MB heap | about 5 s |
| 10-page Arabic PDF report | 2.8 s |
| Test coverage of the business rules (domain code) | 96 % of lines |
| Mobile Lighthouse, dashboard | 85 performance, 100 accessibility |

The timings are from my development PC, not under public load.

## Documentation

| Document | What it answers |
|---|---|
| [Case study](docs/case-study.md) | The problem, the hard parts and what I learned |
| [Business requirements](docs/01-business-requirements.md) | Users, scope, stories and business rules |
| [Architecture](docs/02-architecture.md) | Technology choices with reasons, modules, data, API |
| [Decisions](docs/adr/) | One short record per architecture decision |
| [Feature specs](docs/specs/) | Written before the code |
| [Threat model](docs/threat-model.md) | Security risks and what is done about them |
| [API contract](api/openapi.yaml) | OpenAPI, the source of the frontend's types |

## How it was built

I built ReportHub with Claude Code as an AI pair: I set the scope, approved the specs and decisions, and the work went
through tests, CI and pull requests. [CLAUDE.md](CLAUDE.md) holds the working rules.

## License

[MIT](LICENSE)
