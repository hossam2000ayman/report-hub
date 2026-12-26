# Runbook: ReportHub production and public demo (one PC + Tailscale Funnel)

How both run, how to start them the first time, and what to do when something goes wrong.
Decisions behind it: ADR-010 (hosting), ADR-011 (demo beside production), ADR-007 (one container, probes),
ADR-003 (sessions in PostgreSQL). All commands run from the repo root in PowerShell.

## How it runs

| | Public demo | Production |
|---|---|---|
| Public address | `https://<pc>.<tailnet>.ts.net` (the link to share) | `https://<pc>.<tailnet>.ts.net:8443` |
| Compose file | `infra/docker-compose.demo.yml` | `infra/docker-compose.prod.yml` |
| Settings | `infra/.env.demo` | `infra/.env.prod` |
| App | profile `demo`, on `127.0.0.1:8089` | profile `prod`, on `127.0.0.1:8088` |
| Database volume | `reporthub-demo_pgdata-demo` | `reporthub-prod_pgdata-prod` |
| Data | Seeded; wiped and re-seeded every night at 03:00 Cairo | Real; back it up |

Both apps restart on their own (`unless-stopped`) and are limited to 1 GB of memory. The databases have **no
published port**: only their own app reaches them. Tailscale provides the HTTPS certificate.

**Online only while the PC is on, awake, and Docker Desktop is running.** Fine for a portfolio; for real
customers, move the same image to a paid host (ADR-010).

**Health URLs** (public, no secrets): `/actuator/health/liveness` (is the app running?) and
`/actuator/health/readiness` (also checks the database).

## Settings

Copy `infra/.env.prod.example` to `infra/.env.prod` and `infra/.env.demo.example` to `infra/.env.demo` (both
git-ignored) and fill them in. Never commit them, never paste them in a chat or an issue.

| File | Variable | Secret | Value |
|---|---|---|---|
| both | `DB_NAME`, `DB_USER` | no | `reporthub` |
| both | `DB_PASSWORD` | **yes** | a long random password, different in each file |
| prod | `ADMIN_EMAIL` | no | the first admin's e-mail |
| prod | `ADMIN_INITIAL_PASSWORD` | **yes** | 10–72 characters; you change it at first sign-in, then empty this line |
| demo | `DEMO_PASSWORD` | no | shown on the demo sign-in page (uploader, viewer) |
| demo | `DEMO_ADMIN_PASSWORD` | **yes** | the private demo admin; empty = a random password nobody knows |

A random password in PowerShell (copied to the clipboard, never shown):
`-join ((48..57)+(65..90)+(97..122) | Get-Random -Count 24 | % {[char]$_}) | Set-Clipboard`

## First start

1. **Settings:** create both files as above.
2. **Start** (the first build takes ~10 min):
   ```powershell
   docker compose -f infra/docker-compose.prod.yml --env-file infra/.env.prod up -d --build
   docker compose -f infra/docker-compose.demo.yml --env-file infra/.env.demo up -d --build
   ```
   Wait until `docker ps` shows both apps `healthy`. Production logs `Initial admin created for …`; the demo logs
   `Demo seed done`.
3. **Tailscale:** install the official Windows client from tailscale.com and sign in. In the admin console, rename
   the machine to `reporthub` **before** the next step: machine names are published in a public certificate log.
4. **Funnel:** the first command shows a link to turn on **HTTPS certificates** and **Funnel**: approve both.
   ```powershell
   tailscale funnel --bg 8089                 # demo, port 443
   tailscale funnel --bg --https=8443 8088    # production, port 8443
   ```
5. **First production admin:** open the production URL, sign in with `ADMIN_EMAIL` and the initial password, choose a
   new password. Then empty `ADMIN_INITIAL_PASSWORD` in `infra/.env.prod` and run the production start command again.
6. **Client address check (threat model, spoofing)**, before sharing the link. The sign-in rate limit counts
   failures per client address; if the app saw the proxy's address instead, all visitors would share one
   counter. Signed in as production admin, open `<URL>/api/diagnostics/client-address` from the PC and from your
   phone on mobile data, and compare `resolvedAddress` with each network's public address ("what is my IP"). Both
   apps are behind the same Funnel, so one check covers both.
   - **Both match:** done.
   - **Both show the same private address:** the proxy isn't trusted or doesn't send `X-Forwarded-For`. Add
     `SERVER_TOMCAT_REMOTEIP_INTERNALPROXIES` (a regex of exactly that address) to the app's `environment` in
     both Compose files, restart, and check again. Never set it empty: that trusts no proxy.
7. **Optional:** UptimeRobot monitor on `<URL>/actuator/health/liveness`, every 5 minutes.
8. Put the demo URL in `README.md`.

**Keep the PC available:** Windows Settings → System → Power → Sleep: *Never* when plugged in; Docker Desktop →
Settings → General → *Start Docker Desktop when you sign in*. Funnel's `--bg` setting survives restarts.

## Everyday tasks

- **Update to the latest `main`:** back up production, `git checkout main; git pull`, then both start commands.
  Flyway applies new migrations at start-up.
- **Stop:** the start command with `stop` instead of `up -d --build` (data stays in the volume). **Never** add `-v`
  to `down` for production: that deletes the database.
- **Reset the demo now** (deletes the demo data only; the seed runs again, about a minute):
  ```powershell
  docker compose -f infra/docker-compose.demo.yml --env-file infra/.env.demo down -v
  docker compose -f infra/docker-compose.demo.yml --env-file infra/.env.demo up -d
  ```
- **Logs:** `docker logs -f reporthub-prod-app-1` or `reporthub-demo-app-1`. The app never logs passwords, tokens or
  file contents.
- **Take one offline (it keeps running locally):** `tailscale funnel --https=8443 off` (production) or
  `tailscale funnel --https=443 off` (demo). Both at once: `tailscale funnel reset`. Status: `tailscale funnel status`.

### Backup and restore (production)

A managed database would do this for you; here it's manual. Back up before every update and at least weekly,
to a folder outside the repo (e.g. `D:\backups\reporthub`). The dump is made inside the container and copied
out, because PowerShell 5.1's `>` would corrupt a binary file. The demo needs no backup.

```powershell
$f = "-f","infra/docker-compose.prod.yml","--env-file","infra/.env.prod"
docker compose @f exec postgres pg_dump -U reporthub -d reporthub -Fc -f /tmp/reporthub.dump
docker compose @f cp postgres:/tmp/reporthub.dump "D:\backups\reporthub\reporthub-$(Get-Date -Format yyyy-MM-dd).dump"
```

Restore (replaces all data; the app is stopped meanwhile):

```powershell
$f = "-f","infra/docker-compose.prod.yml","--env-file","infra/.env.prod"
docker compose @f stop app
docker compose @f cp "D:\backups\reporthub\<file>.dump" postgres:/tmp/restore.dump
docker compose @f exec postgres pg_restore --clean --if-exists -U reporthub -d reporthub /tmp/restore.dump
docker compose @f start app
```

## Hosted demo (SnapDeploy + Neon, ADR-012)

The same image, without the PC. Production is never part of this.

1. **Accounts:** sign up at neon.com and snapdeploy.dev with e-mail. Don't connect GitHub. Stop if either asks for a card.
2. **Image:** GitHub → Actions → *Demo image* → Run workflow on `main` with a new version (e.g. `1.0.1`). The first time,
   make the package public: GitHub profile → Packages → report-hub → Package settings → Change visibility.
3. **Database:** a Neon project with PostgreSQL 17. Use the **direct** host name, without `-pooler`.
4. **Container:** SnapDeploy, image `ghcr.io/hossam2000ayman/report-hub:<version>`, port `8080`, and these variables:

   | Variable | Secret | Value |
   |---|---|---|
   | `SPRING_PROFILES_ACTIVE` | no | `demo` |
   | `SERVER_PORT` | no | `8080` |
   | `SPRING_THREADS_VIRTUAL_ENABLED` | no | `false`: **required** with one CPU or less, or the app hangs (ADR-012) |
   | `REPORTHUB_DEMO_READINGS_PER_DAY` | no | `24` |
   | `JAVA_TOOL_OPTIONS` | no | `-Xmx112m -XX:+UseSerialGC -XX:TieredStopAtLevel=1 -Xss512k -XX:+UseCompactObjectHeaders`: **required**, or the host kills the app within three PDFs (ADR-012) |
   | `SERVER_TOMCAT_THREADS_MAX` | no | `10` |
   | `DATABASE_URL` | no | `jdbc:postgresql://<host>/<database>?sslmode=verify-full&sslfactory=org.postgresql.ssl.DefaultJavaSSLFactory` |
   | `DATABASE_USER`, `DATABASE_PASSWORD` | **yes** | from Neon |
   | `DEMO_PASSWORD` | no | 10+ characters, shown on the sign-in page |

5. **Check before sharing:** the list in `docs/plans/D4-plan.md`, including the client address (first start, step 6).

**Update:** publish a new version, then change the tag in SnapDeploy. **Undo:** delete the container and the Neon
project; the PC demo still works. Don't add an uptime monitor: it would use up the 100 free hours in about four days.

## When something is wrong

| Symptom | Likely cause | What to do |
|---|---|---|
| The URL doesn't load | PC asleep or off, Docker Desktop not running, or Funnel off | Wake the PC, start Docker Desktop, `tailscale funnel status` |
| Build stops with `additional privileges requested … fs.read=Dockerfile` | The command was run from Git Bash; seen with Compose 5.6.1 | Run it from PowerShell |
| App container keeps restarting | Wrong `DB_PASSWORD` | Logs: `password authentication failed`. The password is fixed when the volume is first created; use that one |
| No admin can sign in to production | `ADMIN_EMAIL` / `ADMIN_INITIAL_PASSWORD` were empty at the first start | Set both and restart; the bootstrap runs while the users table is empty |
| `ADMIN_INITIAL_PASSWORD doesn't meet the password policy` | Shorter than 10 characters or over 72 bytes | Choose another one and restart |
| Signing in to one app signs you out of the other | Both use the same session cookie name | The demo's Compose file must set `SERVER_SERVLET_SESSION_COOKIE_NAME` (ADR-011) |
| The demo has no data or half of it | The seed was interrupted | Reset the demo (above) |
| Everyone gets "too many attempts" | The app sees the proxy's address for every visitor | Client address check, first start step 6 |
| The app stops answering, health check included, but uses almost no CPU | Virtual threads on a host with one CPU or less | Set `SPRING_THREADS_VIRTUAL_ENABLED=false` and restart (ADR-012) |
| The hosted demo answers 502 after a few PDFs, and its log just stops | The container went over 512 MB and was killed from outside, so Java logs no error | Use the `JAVA_TOOL_OPTIONS` of the hosted demo table (ADR-012) |
| The hosted demo answers 429 "Too many requests" | More than 100 requests a minute from one address; SnapDeploy blocks it for 10 minutes | Wait. Pace any automated check |
| The hosted demo stops at start with `TOO_SHORT` | `DEMO_PASSWORD` has fewer than 10 characters | Set a longer one in the container settings, then Retry |
| `OutOfMemoryError` in logs | A much bigger load than expected | Restart; raise `mem_limit` in the Compose file (the JVM uses 75 % of it) |
