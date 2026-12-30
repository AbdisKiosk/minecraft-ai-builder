# Running the panel

What the operator of a hosted panel needs besides setting it up ([panel.md](panel.md)): deploying, going back, backups
and finding out that something is wrong.

## Deploy

`.github/workflows/build.yaml` tests every pull request: the plugin's build, the panel's types, tests (with a MySQL of
their own) and build, and the Python tests. A push to `main` runs the same tests and only then builds the image, pushes
it to GHCR as `latest` and as its commit's first 7 characters, and tells Coolify to deploy `latest`.

A deploy restarts the panel: chats that are running end, and the servers' plugins reconnect by themselves.

GitHub does not stop anyone from pushing to `main` without a pull request until the repository's owner turns that on:
**Settings > Rules > Rulesets > New branch ruleset**, target the default branch, then require a pull request and the
status checks `test-plugin`, `test-panel` and `test-sdk`.

## Roll back

**Actions > Roll back > Run workflow** with the first 7 characters of the commit to go back to. It makes that commit's
image `latest` again and deploys it. Images have had a tag of their own since 30 December 2026; earlier builds cannot be
gone back to this way.

The database is not rolled back. Migrations run when the panel starts and have no way back, so an older panel runs on the
newer tables. Adding a table or a nullable column is safe for it; renaming or dropping one is not. So do that in two
deploys, and take a backup before merging any new file in `panel/migrations/`.

## Backups

**The database** holds accounts, servers, chats, the history index and the credit ledger, which is the only record of
what each user has left. Two ways to back it up:

- Coolify's scheduled backups on the database's page, stored in S3-compatible storage outside the server.
- `tools/db_backup.py` from any machine that reaches the database, for example nightly from cron:

```bash
DATABASE_URL=mysql://user:password@host:3306/aibuilder python3 tools/db_backup.py backup /srv/backups --docker mysql:8.4
```

It makes `aibuilder-<time>.sql.gz` without blocking the panel, keeps a file only when the dump is whole, and deletes its own
files after 30 days (`--keep-days`), which is what the privacy policy promises for backups. Copy the files off the
machine: they hold personal data, so keep them private.

To restore, make an empty database and load the file into it. The script refuses a database that has tables:

```bash
DATABASE_URL=mysql://user:password@host:3306/aibuilder_restored python3 tools/db_backup.py restore /srv/backups/aibuilder-20261230T030000Z.sql.gz --docker mysql:8.4
```

It ends with the number of rows of every table. Point `DATABASE_URL` at the new database and restart the panel. Practise
this once before you need it, and again now and then. A restored panel needs the same `AUTH0_SECRET`, `RELAY_SECRET` and
`KEY_SECRET`: without them every server needs a new jar and every saved API key must be entered again. Keep a copy of those
where the backups are not.

**R2** holds history files and the users' assets. Losing it loses old pictures and reverts, and every saved asset. Copy
the bucket to a second one on a schedule, for example with `rclone sync`; the client jars under `minecraft/` can be left out,
since the panel downloads them again.

## Know when it is down

- `GET /api/health` answers 200 while the panel and its database work and 503 when the database does not answer. Point an
  uptime service at it. `GET /api/health?live` only says that the process runs; the container's own check uses it.
- `ALERT_WEBHOOK_URL`, a Discord or Slack incoming webhook, gets a line for every error the panel logs: what failed, the
  kind of error and where in the code, at most 20 an hour and the same one once in 15 minutes. The error's own message is
  left out, because it can name a player or hold part of a chat; read it in the panel's log.

## Limits

`panel/lib/server/rateLimit.ts` lists how often one user, server or address may do what costs something: tool calls,
wrong tokens, uploads, chats, checkouts, downloads. Beyond it the panel answers 429 with `Retry-After`. The counts are in
memory and start over with the panel.

Wrong tokens are counted per address. Behind a reverse proxy that is the last entry of `X-Forwarded-For`, so with a
second proxy in front of the first (Cloudflare's, for example) many users can share one; raise `badToken` then.

## Development machines

Keep production's `DATABASE_URL` and keys off them. `npm run dev` refuses to start on a database that is not local, since
starting the panel runs its migrations; `ALLOW_REMOTE_DB=1` overrides that.
