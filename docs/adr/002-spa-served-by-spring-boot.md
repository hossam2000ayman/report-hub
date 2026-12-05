# ADR-002: Vue SPA served by Spring Boot (same origin)

- **Status:** Accepted (2026-12-05)
- **Date:** 2026-12-05
- **Traces to:** NFR-04, G-4

## Context
The Vue 3 frontend and the Spring Boot API must reach users over HTTPS on free hosting. We use session cookies
(ADR-003), which work most simply when the page and the API share one origin.

## Options considered
| Option | Pros | Cons |
|---|---|---|
| A. Build Vue, copy into the Boot jar, one container (chosen) | Same origin: no CORS, cookies just work; one container, one URL | Frontend and backend always deploy together; a frontend fix redeploys the API |
| B. Frontend on a static host (Cloudflare Pages/Vercel), API on Render | Fast CDN for static files; independent deploys | Cross-origin: CORS config, `SameSite=None` cookies, two deploys to keep in sync |
| C. Reverse proxy (Nginx/Caddy) in front of both | Same origin with separate builds | Another moving part and container on free hosting |

## Decision
We will use **A**: a multi-stage Docker build compiles the Vue app, puts it in `src/main/resources/static`, and the
Boot jar serves it. Spring forwards unknown non-API routes to `index.html` so Vue Router deep links work.

## Consequences
- Positive: simplest secure setup with sessions; one URL for the demo; no CORS code.
- Negative / risks: coupled deploys; static files served by the JVM instead of a CDN (fine at this size).
- What would make us revisit this: real traffic needing a CDN, or a mobile app needing token auth (that's P3).

## Learning notes (tutor mode)
"Same origin" means same scheme + host + port. When page and API share it, the browser sends cookies
automatically and CORS never comes up.
