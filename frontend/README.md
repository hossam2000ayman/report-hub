# ReportHub frontend

Vue 3 + TypeScript (strict) + Vite, Pinia, Vue Router, vue-i18n (Arabic/English, RTL).
Commands and rules: see the root `CLAUDE.md`.

- `src/i18n/` — `en.json`, `ar.json`; `setLocale()` also sets `<html lang dir>`.
- `src/api/schema.d.ts` — generated from `../api/openapi.yaml` by `pnpm gen:api`. Never edit by hand.
- Styles use CSS logical properties (`margin-inline`, `padding-block`…) so RTL works without extra CSS.
