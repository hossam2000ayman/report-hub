# ADR-008: Pin PrimeVue to 4.5.x (MIT) instead of PrimeVue 5 (license key)

- **Status:** Accepted (2026-12-19)
- **Date:** 2026-12-19
- **Traces to:** architecture §2 (UI kit), NFR-03 (RTL), F1.4 onward (every screen)

## Context
The architecture chose PrimeVue + Tailwind when PrimeVue was MIT-licensed. While building F1.4 we installed the latest
release, PrimeVue 5.0.6. Its npm license field is now "SEE LICENSE IN LICENSE.md", the setup guide asks for a PrimeUI
license key (a free community key or a paid one, both through a PrimeTek account), and without a key every page shows
an "Invalid PrimeUI License" badge. PrimeIcons 8 changed its license the same way. ReportHub is a public portfolio
app shown to paying clients, so the community terms would need checking, and the app would depend on an account.

## Options considered
| Option | Pros | Cons |
|---|---|---|
| A. Pin PrimeVue `~4.5.5`, `@primeuix/themes` `~2.0.3`, PrimeIcons `~7.0.0` (all MIT) | No key, no account, same components, RTL and Tailwind plugin as planned; specs F2–F7 stay valid | No new features from v5; v4 maintenance may slow down |
| B. PrimeVue 5 + a PrimeUI license key in an env variable | Latest version | Account and license terms to check; a missing key in an environment breaks the UI badge-free promise |
| C. Switch to another MIT library (Reka UI/shadcn-vue, Naive UI) | Clearly free | Rework of every spec's UX section; no ready DataTable as complete as PrimeVue's |

## Decision
We will use **A**. Tilde ranges (`~`) allow bug-fix releases only, so an update can never jump to a version with
other terms. The PrimeVue MCP serves v5 docs; components we use are checked against v4 by the type-check and tests.

## Consequences
- Positive: zero licensing questions for a public demo; F1.4 bundle 108 kB gzip (smaller than with v5).
- Negative / risks: we stay on a maintenance line; security fixes depend on PrimeTek continuing 4.x releases.
- What would make us revisit this: a security issue fixed only in v5, or a needed feature only in v5. Re-check in
  the Phase 6 security review (H1): `pnpm audit` and PrimeVue 4.x release activity.

## Learning notes (tutor mode)
Read the license of a dependency before building on it, and pin the major version: "latest" can change terms, not only
code. Checking the npm `license` field of every candidate version took one command and avoided a costly surprise.
