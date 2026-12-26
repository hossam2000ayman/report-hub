# Case study: ReportHub

**From a monthly pile of Excel files to one dashboard and a PDF report.**
[Live demo](https://reporthub-demo-0ea9b.containers.snapdeploy.app) · [Code](https://github.com/hossam2000ayman/report-hub)

> ReportHub is a portfolio project. The company and its data are invented; the problem is a common one.

## The problem

A facilities company has 13 warehouses. Each month every supervisor sends a spreadsheet of temperature and humidity
readings. Someone at head office fixes the formats, copies everything into a master file, builds charts and emails a
PDF. The report arrives late, and one wrong cell can spoil it without anyone noticing.

## What I built

- Supervisors upload their file and see at once whether it is accepted. If not, every error is listed with its row,
  column and value.
- Managers see KPIs, trends, a comparison of sites, alerts and which sites have not uploaded yet.
- One click creates the management report as a PDF, in Arabic or English.

![Dashboard](images/dashboard-en.png)

## The hard parts

**Trusting the data.** A file is accepted only if every row is valid. Accepting the good rows and skipping the bad ones
sounds friendlier, but the manager would then read totals with silent gaps. A new file for the same month replaces
the old one, which stays in the history.

**Large files on a small server.** Opening a whole Excel workbook in memory is the easy way and can use hundreds of
megabytes. ReportHub reads it as a stream instead: a 9.4 MB file with 50,000 rows takes about 5 seconds with a 384 MB
memory limit. It also refuses files crafted to expand and exhaust the server.

**Arabic in a PDF.** Arabic letters join and run right to left, while numbers and codes inside them run left to right.
I tested the PDF library with real Arabic pages before committing to it. A 10-page Arabic report with charts takes
2.8 seconds.

**A fast dashboard.** The database calculates the KPIs in one pass over the stored rows. On 911,810 rows the median is
8 ms, so there is no cache that could show old numbers.

**A public demo that stays safe.** Visitors sign in with one click but cannot change accounts, and the data resets every
night. The demo and the production copy run separately, each with its own database.

## A bug only the public address could show

All tests passed, yet the first public visit got "403 Forbidden". A security check meant only for a local maintenance
port was also active on the public one, and it accepted only the name `localhost`, which is what every test used. I
reproduced it with a failing test, fixed the cause, and the test now guards it.

## Measured results

| What | Result |
|---|---|
| Dashboard query, 911,810 rows | 8 ms median |
| 50,000-row Excel upload | about 5 s |
| 10-page Arabic PDF | 2.8 s |
| Mobile Lighthouse, dashboard | 85 performance, 100 accessibility |

Measured on my development PC.

## Technology

Java 25, Spring Boot 4, Vue 3 with TypeScript, PostgreSQL 17, Docker and GitHub Actions. I worked with Claude Code as an
AI pair, from written specs and decision records to tests and pull requests.
