# Runbook: ReportHub production (one PC + Tailscale Funnel)

How production runs, how to start it the first time, and what to do when something goes wrong.
Decisions behind it: ADR-010 (hosting), ADR-007 (one container, probes), ADR-003 (sessions in PostgreSQL).
All commands run from the repo root in PowerShell.

## How it runs

| Part | Where | Notes |
|---|---|---|
| App | Container `reporthub-prod-app-1`, profile `prod`, from `infra/docker-compose.prod.yml` | Listens on `127.0.0.1:8088` only; `restart: unless-stopped` |
| Database | Container `reporthub-prod-postgres-1`, PostgreSQL 17, volume `reporthub-prod_pgdata-prod` | **No published port**: only the app reaches it. Separate from the development database |
| Public address | Tailscale Funnel → `https://<pc>.<tailnet>.ts.net` | HTTPS certificate by Tailscale; forwards to `127.0.0.1:8088` |
| Uptime (optional) | UptimeRobot HTTP monitor on `/actuator/health/liveness` | E-mails you when the PC is off |

**Online only while the PC is on, awake, and Docker Desktop is running.** Fine for a portfolio; for real
customers, move the same image to a paid host (ADR-010).

**Health URLs** (public, no secrets): `/actuator/health/liveness` (is the app running?) and
`/actuator/health/readiness` (also checks the database).

## Settings: `infra/.env.prod`

Copy `infra/.env.prod.example` to `infra/.env.prod` (git-ignored) and fill it in. Never commit it, never paste
it in a chat or an issue.

| Variable | Secret | Value |
|---|---|---|
| `DB_NAME`, `DB_USER` | no | `reporthub` |
| `DB_PASSWORD` | **yes** | a new long random password, used only here |
| `ADMIN_EMAIL` | no | the first admin's e-mail |
| `ADMIN_INITIAL_PASSWORD` | **yes** | 10–72 characters; you change it at first sign-in, then empty this line |

A random password in PowerShell (copied to the clipboard, never shown):
`-join ((48..57)+(65..90)+(97..122) | Get-Random -Count 24 | % {[char]$_}) | Set-Clipboard`

## First start

1. **Settings:** create `infra/.env.prod` as above.
2. **Start:** `docker compose -f infra/docker-compose.prod.yml --env-file infra/.env.prod up -d --build`
   (the first build takes ~10 min). Wait until `docker compose -f infra/docker-compose.prod.yml ps` shows the
   app `healthy`, or `curl http://127.0.0.1:8088/actuator/health/liveness` returns `{"status":"UP"}`. The log
   line `Initial admin created for …` means the first admin exists.
3. **Tailscale:** install the official Windows client from tailscale.com and sign in. Then run
   `tailscale funnel --bg 8088`. The first time, it shows a link to turn on **HTTPS certificates** and
   **Funnel** for your tailnet: approve both. It prints the public URL.
4. **First admin:** open the URL, sign in with `ADMIN_EMAIL` and the initial password, choose a new password.
   Then empty `ADMIN_INITIAL_PASSWORD` in `infra/.env.prod` and run the start command again.
5. **Client address check (threat model, spoofing)**, before sharing the link. The sign-in rate limit counts
   failures per client address; if the app saw the proxy's address instead, all visitors would share one
   counter. Signed in as admin, open `<URL>/api/diagnostics/client-address` from the PC and from your phone on
   mobile data, and compare `resolvedAddress` with each network's public address ("what is my IP").
   - **Both match:** done.
   - **Both show the same private address:** the proxy isn't trusted or doesn't send `X-Forwarded-For`. Add
     `SERVER_TOMCAT_REMOTEIP_INTERNALPROXIES` (a regex of exactly that address) to the app's `environment` in
     `infra/docker-compose.prod.yml`, restart, and check again. Never set it empty: that trusts no proxy.
6. **Optional:** UptimeRobot monitor on `<URL>/actuator/health/liveness`, every 5 minutes.
7. Put the URL in `README.md`.

**Keep the PC available:** Windows Settings → System → Power → Sleep: *Never* when plugged in; Docker Desktop →
Settings → General → *Start Docker Desktop when you sign in*. The containers restart on their own
(`unless-stopped`), and Funnel's `--bg` setting survives Tailscale restarts.

## Everyday tasks

- **Update to the latest `main`:** take a backup, `git checkout main; git pull`, then the start command.
  Flyway applies new migrations at start-up.
- **Stop:** `docker compose -f infra/docker-compose.prod.yml --env-file infra/.env.prod stop` (data stays in the
  volume). **Never** add `-v` to `down`: that deletes the database.
- **Logs:** `docker compose -f infra/docker-compose.prod.yml logs -f app`. The app never logs passwords, tokens
  or file contents.
- **Take the site offline (keep it running locally):** `tailscale funnel reset`; back online with
  `tailscale funnel --bg 8088`. Status: `tailscale funnel status`.

### Backup and restore

A managed database would do this for you; here it's manual. Back up before every update and at least weekly,
to a folder outside the repo (e.g. `D:\backups\reporthub`). The dump is made inside the container and copied
out, because PowerShell 5.1's `>` would corrupt a binary file.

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

## When something is wrong

| Symptom | Likely cause | What to do |
|---|---|---|
| The URL doesn't load | PC asleep or off, Docker Desktop not running, or Funnel off | Wake the PC, start Docker Desktop, `tailscale funnel status` |
| App container keeps restarting | Wrong `DB_PASSWORD` | Logs: `password authentication failed`. The password is fixed when the volume is first created; use that one |
| No admin can sign in | `ADMIN_EMAIL` / `ADMIN_INITIAL_PASSWORD` were empty at the first start | Set both and restart; the bootstrap runs while the users table is empty |
| `ADMIN_INITIAL_PASSWORD doesn't meet the password policy` | Shorter than 10 characters or over 72 bytes | Choose another one and restart |
| Everyone gets "too many attempts" | The app sees the proxy's address for every visitor | Client address check, first start step 5 |
| `OutOfMemoryError` in logs | A much bigger load than expected | Restart; the image uses `-XX:MaxRAMPercentage=75` of the memory Docker gives it |
