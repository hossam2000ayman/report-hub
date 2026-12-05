# ADR-003: Session-cookie authentication over JWT

- **Status:** Accepted (2026-12-05)
- **Date:** 2026-12-05
- **Traces to:** NFR-04, BR-05, BR-14, US-02

## Context
Users sign in with email + password and stay signed in for 8 hours (US-02). The SPA is same-origin (ADR-002).
Deactivating a user must take effect immediately (BR-14).

## Options considered
| Option | Pros | Cons |
|---|---|---|
| A. Spring Security server session, HttpOnly + Secure + SameSite=Lax cookie, CSRF token (chosen) | Built in; JavaScript can't read the cookie (XSS can't steal it); logout and deactivation are instant | Server keeps session state; needs CSRF protection |
| B. JWT access + refresh tokens | Stateless; works for mobile and other origins | Revocation is hard (token valid until expiry); where to store it in the browser safely; more code |
| C. External identity provider (Keycloak/Auth0) | Delegated security, SSO | Another service to host or pay for; overkill for one company |

## Decision
We will use **A**, with sessions stored in PostgreSQL via **Spring Session JDBC** (see "Challenge" below).
Passwords hashed with BCrypt. Session timeout 8 hours. CSRF token via Spring's cookie-to-header
pattern so the SPA sends it on every change request. Authorization checked on the server for every endpoint (BR-05).

## Consequences
- Positive: least code for strong security; instant logout/deactivation; no token storage problem.
- Negative / risks: one extra table (`spring_session`) and a DB read per request; expired sessions must be cleaned (Spring Session does this on a schedule).
- What would make us revisit this: a mobile client or third-party API access. JWT is P3's lesson.

## Challenge (Session 2): in-memory sessions vs free hosting
The first draft kept sessions in server memory. **Evidence against it:** ADR-007 hosts on Render free, which
sleeps after ~15 minutes idle. Sleeping stops the container, so every in-memory session is lost and users are
signed out, which breaks US-02 ("stay signed in for the working day"). Every deploy would sign everyone out too.
**Result:** store sessions in PostgreSQL with Spring Session JDBC (part of the Spring portfolio, no new
infrastructure). Sessions now survive sleep, restarts and deploys, and a second instance would just work.

## Learning notes (tutor mode)
Cookies are sent automatically, which is why CSRF exists: another site could trigger a request with your cookie.
The CSRF token proves the request came from our own page.
