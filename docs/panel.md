# Panel

`panel/` is the web panel: a hosted, multi-user Next.js app. People sign up, add their Minecraft servers, invite others
and get an access token for each server to connect Claude Code. Each server's AIBuilder plugin connects **out** to the panel over a WebSocket
and never opens a port on the Minecraft server: the panel is the only way to reach it. The panel serves that server's
MCP and REST endpoints under `/s/<server>/`, shows live job progress, and keeps a git-like history of every edit with before/after pictures and
revert.

```
Claude Code / SDK ──HTTPS──▶ panel  /s/<server>/mcp, /s/<server>/api/<tool>   (access token aibc_…)
Browser           ──HTTPS──▶ panel  pages, /api/…, /api/events               (Auth0 session)
Paper server      ──wss────▶ panel  /relay                                   (server token aibs_…)
                              │
                              ├── Anthropic or OpenRouter: the chat's requests, each with its user's own API key
                              ├── MySQL: users, servers, memberships, invites, access tokens, history index, chats
                              └── R2: archived history, Minecraft client jars
```

Next.js alone cannot hold WebSockets, so `server.ts` runs Next.js inside a plain Node HTTP server and takes `/relay`
and `/s/` itself. Next attaches its own upgrade listener for hot reload; `server.ts` must not hand upgrades to it too.

## Run it locally

```bash
cd panel
cp .env.example .env.local   # then fill it in
npm install
npm run dev                  # http://localhost:3000
```

The Auth0 application is a Regular Web Application with `http://localhost:3000/auth/callback` as a callback URL and
`http://localhost:3000` as a logout URL. Database migrations in `migrations/` run when the app starts; add a new file
for every change and never edit one that has run. All times are UTC: each connection sets its time zone, whatever the
MySQL server's own is.

`npm run typecheck` checks the TypeScript and `npm test` runs the unit tests (Node 22.18+).

Outside the image, the plugin download serves the newest jar in `plugin/core/build/libs/` (run `./gradlew build` in
`plugin/` first), or in `PLUGIN_JAR_DIR` when that is set; without a jar it answers 404.

## Deploy

`panel/Dockerfile` builds the image. Its build context is the repository root, because it also builds the plugin jar
from `plugin/` for the panel to offer as a download (in Coolify: base directory `/`, Dockerfile location
`/panel/Dockerfile`):

```bash
docker build -f panel/Dockerfile --build-arg GIT_COMMIT=$(git rev-parse --short HEAD) -t aibuilder-panel .
docker run --env-file panel.env -p 3000:3000 aibuilder-panel
```

Set the variables from `.env.example`, with `APP_BASE_URL` the public `https://` address; the plugins then use the
matching `wss://` address. `GIT_COMMIT` (or `SOURCE_COMMIT`, which Coolify passes) is the commit in the plugin jar's
name; without it the downloads are named without one. The container listens on port 3000 and answers `GET /api/health`.
Deploys, rolling back, backups and alerts are in [operations.md](operations.md). Put TLS in front of it:
tokens and the session cookie travel in every request.

## Connect a Minecraft server

On the dashboard, name the server and press **Add server & download plugin**. The panel makes the server and downloads
`AIBuilder-<server>-<commit>.jar` with the server's relay settings inside (`aibuilder-setup.properties`, added by
`lib/server/jarSetup.ts`). Put it in the server's `plugins` folder next to WorldEdit and restart: on start the plugin
writes those settings into `plugins/AIBuilder/config.yml` (`JarSetup`) and connects. The setup page waits for that
connection live and then shows how to connect Claude Code.

The panel does not store relay tokens, only their hash and a seed: a token is `HMAC(RELAY_SECRET or AUTH0_SECRET, seed)`
(`lib/server/relayToken.ts`), so the same jar can be downloaded again from the server's settings and keeps working.
**Disconnect and make a new key** gives the server a new seed: the old jar stops working until a fresh download is
installed. Changing `AUTH0_SECRET` (without a `RELAY_SECRET`) has the same effect on the next download of each server.

The plugin applies the jar's settings once; a marker file (`plugins/AIBuilder/.jar-setup`) remembers which. Edits to
`config.yml` after that win, until a jar with different settings is installed. To set a server up by hand, take the
plain jar from `/download/AIBuilder.jar` and the settings from **Restarted, but it doesn't connect?** on the setup page:

```yaml
relay:
  url: "wss://panel.example.com"
  token: "aibs_..."
```

Run `/aibuilder` in the console to see the relay status. If the panel is unreachable, the plugin keeps retrying,
backing off up to one minute. Edits that are running keep going while it is disconnected.

For a dev server (`./gradlew :core:runServer` in `plugin/`), run the panel locally too (`npm run dev`), add the server
there and put the downloaded jar's settings, or the jar itself, in `plugin/core/run/<version>/plugins/`; the relay URL is
`ws://127.0.0.1:3000`. Claude Code, `tools/mcp_cli.py` and the SDK then use `AIBUILDER_URL=http://127.0.0.1:3000/s/<server>`.

## Connect an AI assistant

Each user has one access token (`aibc_`) per server, and it opens that server only. **Connect your AI** (on the setup
page and the server page) makes it the first time and shows the server's MCP address and the `Authorization: Bearer` header for any assistant
that can use MCP servers, and one command that gives Claude Code both:

```bash
claude mcp add --transport http --scope user minecraft-<server name> https://panel.example.com/s/<server>/mcp --header "Authorization: Bearer aibc_..."
```

Like relay tokens, access tokens are derived from a stored seed (`lib/server/accessTokens.ts`), so the details can be
shown again: Connect your AI shows the same ones every time, and **Access tokens** lists a user's tokens with **Show
details** and **Revoke**. **Make a new token** replaces it; the old one stops working. A token goes when its user leaves
the server, and is refused there while their role is below builder.

In this repository, `mcp.json` works for one server as it is:

```bash
export AIBUILDER_URL=https://panel.example.com/s/<server> AIBUILDER_TOKEN=aibc_...
```

For several servers in one session, add one entry per server, each with that server's token:

```json
{
  "mcpServers": {
    "survival": { "type": "http", "url": "https://panel.example.com/s/<server id>/mcp",
                  "headers": { "Authorization": "Bearer ${SURVIVAL_TOKEN}" } },
    "creative": { "type": "http", "url": "https://panel.example.com/s/<other server id>/mcp",
                  "headers": { "Authorization": "Bearer ${CREATIVE_TOKEN}" } }
  }
}
```

The Python SDK works the same way, through `AIBUILDER_URL=https://panel.example.com/s/<server>` and that server's
`AIBUILDER_TOKEN`, so build scripts can run against several servers in parallel.

## AI chat

**Chat with AI** on a server's page (builders and up) is an AI building from the browser, without Claude Code.
It runs on credits bought on the panel (see [Credits](#credits)), or on the user's own API key for one of two providers,
which bills them; a Claude subscription includes neither:

| Provider | Key | Requests go to |
| --- | --- | --- |
| Anthropic | `sk-ant-…`, from the Claude Console | `https://api.anthropic.com/v1/messages` |
| OpenRouter | `sk-or-…`, from openrouter.ai | `https://openrouter.ai/api/v1/messages`, OpenRouter's Anthropic-compatible endpoint, asking it to prefer Anthropic's own API (`provider.order`) |

Both take the same Messages API, so one loop serves both (`lib/server/chat/providers.ts` holds what differs).

- **Models.** Through Anthropic: Claude Opus 5.5 (the default), Sonnet 5.5, Haiku 5.5 and Fable 5.2. Through
  OpenRouter: every model in its public catalog that can call tools on the Messages API (some 320, Claude first, then
  newest first), read at most every ten minutes (`lib/server/chat/models.ts`); the page searches them and shows each
  one's price per million tokens and context. When the catalog can't be read, the same four Claude models stand in.
- **What each model is sent.** Claude 4.6 and later get adaptive thinking at effort `high`; every Claude model gets
  Anthropic's prompt caching, and through OpenRouter a preference for Anthropic's own API. Any other model gets the
  plain Messages API, so it reasons as it does by default, and its answer is capped at the most output OpenRouter
  lists for it. A model that cannot take images gets a note in place of each render, telling it to use
  `check_region` and `read_region` instead. The build advice in the prompt was tuned on Claude models, so other models may
  build worse; the picker says so.
- **Keys.** **Access tokens** → **API keys for the chat**, one per provider. The panel checks a key with its provider
  once, at no cost (Anthropic's model list, OpenRouter's `/api/v1/key`), stores it sealed with AES-256-GCM under
  `KEY_SECRET` (`AUTH0_SECRET` without it; `lib/server/secretBox.ts`) and shows only its last four characters again.
  No answer of the API carries a key. Every client is built with its address and key given explicitly, so an
  `ANTHROPIC_API_KEY`, `ANTHROPIC_AUTH_TOKEN` or `ANTHROPIC_BASE_URL` in the panel's environment never mixes with a
  user's request. Users cannot enter an address of their own: the panel would send their key there from its own network.
- **Provider per chat.** A new chat uses the provider picked with its model (the first one the user has a key for by
  default) and keeps it: the model can change between messages, the provider cannot, because thinking blocks that one
  provider's account returned are not for another's. A chat whose provider's key was removed asks for the key or a new chat.
- **Tools.** The chat sends the plugin the same MCP messages Claude Code sends to `/s/<server>/mcp`, down the relay as
  the signed-in user (`lib/server/chat/mcp.ts`). So its edits pass the same checks as any other: limits, review mode
  (they go into the draft, and the tool's card links to it), WorldGuard protection, history and undo. The builder role
  is checked when a message is sent and again before each round of tool calls.
- **Prompt.** The plugin's own instructions (from its MCP `initialize`) and this repository's `build` and
  `build-style` skills, without their parts about scripts and subagents: the chat has no shell
  (`lib/server/chat/prompt.ts`). It is fixed by a chat's first turn, so later requests reuse the prompt cache.
- **Pictures.** A message can carry three pictures (JPEG, PNG, WebP; the page scales them to 1024 pixels a side), as an
  example of what to build. They are stored with the chat and sent to its provider with every later message, like the
  rest of the conversation. Only models that see images take them; on a change to one that does not, each becomes a note.
- **Style, size and detail** are pickers on a new chat. What is picked is added to the message as a line the user sees.
  The styles are the plugin's (`Styles.java`); a test compares the two lists.
- **Review.** With **Review and improve the build** on (the default, kept per browser), a turn that built something ends
  with a second look (`lib/server/chat/review.ts`): the panel runs `check_region`, with `checks=design` too, and takes three
  renders, one request with a clean context and no tools names at most six fixes, and the builder gets up to 12 requests to make them.
  Once per message, not for builds over 160 blocks wide, and it uses tokens or credits like the rest of the turn. The
  plugin says where a call built in the result's `_meta.built`, which the model never sees. In the API it is off unless the message says `"review": true`.
- **Turns.** A turn runs on the panel, not in the request that started it (`lib/server/chat/runs.ts`): closing the
  page does not stop a build, and the page follows a turn over server-sent events that replay from the turn's start.
  **Stop** ends it at once while the model writes, and after the running tool call otherwise. A turn asks the model at most
  40 times; after that, "continue" starts the next one. A user can have three turns running.
- **Storage.** `api_keys`, `chats` and `chat_messages` (migrations `011_chat.sql` to `013_chat_providers.sql`): the
  messages as the Messages API takes them, renders included, because a later turn sends the history back unchanged. A
  chat is its user's alone. Deleting it leaves what it built in the world and in the history.
- **Restart.** The panel's turns end when it restarts. What they stored stays, and the chat's next message first
  answers tool calls that were left open with "interrupted", so the model checks the world before repeating one.
- **Cost.** On the user's own key the page shows the tokens a chat has used. The panel sets no spending limit there:
  set one with the provider (a workspace limit in the Claude Console, a credit limit on the OpenRouter key). An
  OpenRouter account out of credit ends the turn with a message saying so. On credits the page shows what the chat
  has cost in dollars.

| Route | What it does |
| --- | --- |
| `GET /api/account/api-keys` | the caller's keys: `{keys: {anthropic, openrouter}}`, each `{hint, created, usable}` or null |
| `PUT/DELETE /api/account/api-keys/<provider>` | save `{key}` (after the provider accepts it) or remove the key |
| `GET /api/chat-models` | the models per source: `{models: {anthropic, openrouter, credits?}, stale}` |
| `GET /api/servers/<id>/chats` | the caller's chats there; `providers` they can pay with (their keys' providers, then `credits`); `credits`, their balance |
| `POST /api/servers/<id>/chats` | a new chat from its first message `{text, images?, review?, provider?, model?}`, `images` being up to three `{type, data}` in base64; `provider` may be `credits` |
| `GET/POST/DELETE /api/servers/<id>/chats/<chat>` | the chat as the page shows it; the next message `{text, images?, review?, model?}`; delete |
| `GET /api/servers/<id>/chats/<chat>/events` | the running turn's events: `text`, `tool`, `result`, `reviewing`, `review`, `usage`, `cost`, `end` |
| `POST /api/servers/<id>/chats/<chat>/stop` | stop the running turn |

### Credits

Credits are a prepaid balance in US dollars that pays for chats on the panel's own Anthropic key, so a user needs no
key of their own. The panel sells them when `STRIPE_SECRET_KEY` and `CREDITS_ANTHROPIC_KEY` are both set. The own-key
providers stay as they are, and nothing on a user's own key is charged.

- **Buying.** **Billing** → **Credits** links to `/api/billing/credits?amount=<dollars>`, a one-time payment in Stripe
  Checkout: $10 at least and $500 at most (`MIN_TOPUP`, `MAX_TOPUP` in `lib/credits.ts`). A dollar paid, before tax, is
  a dollar of credits. The panel sets no expiry.
- **Price.** Each request to the model costs what Anthropic charges for it plus 60% (`MARKUP`), rounded up to a
  millionth of a dollar. Anthropic's prices are the `CLAUDE` table in `lib/chat.ts`: input, output, and the prompt
  cache's writes and reads, which have prices of their own; Haiku 5.5 costs five times as much for a request whose
  prompt is over 100,000 tokens. **When Anthropic changes a price, change that table**: credits are charged from it,
  not from Anthropic's bill. The model picker shows the prices credits pay, e.g. $6.40 / $32 per million tokens for Opus 5.5.
- **Models.** The four Claude models of the Anthropic provider. A chat on credits keeps that source, like a provider.
- **Charging.** `lib/server/chat/meter.ts` charges every request when its answer is complete, and a request that
  was stopped or broke off for what had arrived. A turn needs a balance above zero to start, and the balance is
  checked again after every answer that calls tools: at zero or below, the calls are not run and the turn ends asking
  for a top-up. So a balance goes at most one request below zero, and the next top-up covers it.
- **Ledger.** `credit_ledger` (migration `014_credits.sql`) has one row per top-up, per turn of a chat, per refund
  and per disputed payment; the balance is the sum of an account's rows and is stored nowhere else. The entry of a
  turn grows with each of its requests, so a panel that stops mid-turn has still charged what was used.
- **Refunds and disputes.** Refund a top-up in Stripe and the webhook takes the refunded amount off the balance; a
  dispute takes its amount off when it opens and gives it back if it is won. Both can leave a balance below zero when
  the credits were already spent.
- **Failures.** When Anthropic refuses the panel's key (revoked, out of money, no access to the model) the turn ends
  with a message that the problem is on the panel's side, and the server log has the reason.
- **Your side.** The key in `CREDITS_ANTHROPIC_KEY` is billed for every chat on credits, and its rate limits are
  shared by all of them: give it a workspace of its own in the Claude Console, with a spend limit. The terms of the
  sale (refunds, VAT, what users may do with the chat) are the operator's to write.

## Roles

| Role | Can |
| --- | --- |
| owner | everything, including downloading the server's plugin, giving it a new key and deleting it |
| admin | approve and reject drafts, revert edits, rename, invite and manage builders and viewers |
| builder | build through Claude Code and scripts with their access token for the server, use the AI chat on the panel, promote regions |
| viewer | see jobs, history and drafts |

Invite links are single use and last seven days. Owners invite admins, builders and viewers; admins invite builders
and viewers. A member can be changed or removed only by someone ranked above them, and anyone but the owner can leave.
The open invites of a member who is removed, leaves or can no longer invite stop working.

An access token (`aibc_`) builds on one server as its user, so treat it like an SSH key. A server token (`aibs_`) only
lets a server connect as itself.

## Billing

The panel can sell plans through Stripe. It does so only when `STRIPE_SECRET_KEY` is set: without it the panel sells
nothing and limits nothing, which is how a self-hosted panel runs.

`lib/plans.ts` holds the plans (Free, Pro, Studio), their prices and limits, and the words of every refusal; the
pricing page reads its numbers from it. While `PRO_INCLUDES_STUDIO` is true, Pro allows what Studio does: that is the
temporary discount, and the constant is the one switch that ends it. Only Pro is sold for now.

The account that owns a server pays, and the server has its owner's plan; members use it. Only the owner can upgrade
a server: a member who meets one of its limits is pointed to the owner, not to their own Billing page. A refusal
answers 402 with the reason:

| Limit | Refused where |
|---|---|
| Servers an account owns | adding a server |
| Members of a server | making an invite, and again when it is accepted |
| History window | older entries are left out of the list and counted as closed; opening or reverting one is refused |
| Asset library | saving, uploading and sharing, from the panel, from the AI and in game; existing assets stay usable |
| REST API | `/s/<server>/api/*`; MCP is in every plan |
| Promote | between two servers; within one server it is allowed |
| Review mode | by the plugin: while `review.enabled` is on, the AI's edits are refused with the reason |
| WorldGuard protection | by the plugin: while `worldguard.protect` is on, the AI's edits are refused with the reason |

Nothing is deleted on a downgrade or a failed payment: what is over the limit stays and only more is refused. While
Stripe retries a card (`past_due`) the plan is kept.

Making WorldGuard regions is in every plan: with WorldGuard installed the AI has a `worldguard` tool, for the chat and
for Claude Code alike, unless the server sets `worldguard.edit: false`. Region changes are not in the history and `undo`
does not cover them; the server console logs each with what the region was before.

Review mode and WorldGuard protection are settings in the plugin's `config.yml`, so the plugin enforces them. The
panel says what the owner's plan allows in the relay's `welcome`, and again in a `plan` frame when `syncCustomer`
reads a new plan (`RelayHub#planChanged`). While a setting is on that the plan lacks, the plugin refuses the AI's
edits and `decorate` rather than place them without the draft or the protection; `get_context` says so in
`edits_refused` and the server console logs it. The owner upgrades, or turns the setting off and restarts the
server. Approving, rejecting and reverting on the panel stay open, so a draft made before a downgrade is not stuck.
A plugin from before this ignores the fields and is not limited, and so is a plan the panel could not read.

**Billing** in the dashboard (shown only when the panel sells plans) has the account's plan and two links:
`/api/billing/checkout` redirects to Stripe Checkout, which returns to `/api/billing/return`, and `/api/billing/portal`
opens Stripe's Customer Portal to change the card or cancel. The plan is kept on the user's row (`users.plan`,
`plan_status`, `plan_renews_at`, `plan_cancels`). Every path that changes it (`return` and the webhook) calls
`syncCustomer` in `lib/server/billing.ts`, which asks Stripe for the customer's subscriptions and stores what they
grant (`planState` in `lib/plans.ts`), so events may arrive late, twice or out of order.

To set it up:

- `STRIPE_SECRET_KEY`, and `STRIPE_PRICE_PRO`: the Pro price (`price_…`) or its product (`prod_…`, whose default
  price is used).
- Register `POST /api/billing/webhook` in Stripe for `checkout.session.completed` and
  `customer.subscription.created`, `.updated` and `.deleted`, and set its signing secret as `STRIPE_WEBHOOK_SECRET`.
  Without the webhook a change made in the portal (a cancellation, a card that fails) does not reach the panel.
  Locally, `stripe listen --forward-to localhost:3000/api/billing/webhook` forwards events and prints the secret.
- To sell [credits](#credits) too: `CREDITS_ANTHROPIC_KEY`, an Anthropic API key of the panel's own, and add
  `checkout.session.async_payment_succeeded`, `charge.refunded`, `charge.dispute.created` and `charge.dispute.closed`
  to the webhook's events. A top-up is credited when its buyer returns from Checkout and again, to no effect, by the
  webhook; refunds and disputes reach the panel through the webhook only.
- VAT, with prices that include it. Checkout turns on Stripe Tax (`saleTerms` in `lib/server/billing.ts`), which
  works out the VAT from where the buyer is, takes a business's VAT number for reverse charge, and saves the address
  and name it collects onto the customer. In the Dashboard: activate Stripe Tax with the business address and its
  registrations, and give the Pro price the tax behaviour **inclusive** (a credits top-up sets it itself, so a dollar
  paid is a dollar of credits). `STRIPE_TAX=off` sells without tax, for a seller who is not VAT-registered.
- The terms. Every Checkout has a required box: "I agree to the Terms and ask for my purchase to start now. If I
  withdraw within 14 days, I get back the part I have not used", linking `/terms` and `/refunds`. EU consumer law
  needs that request before a service may start inside the 14 days a consumer can withdraw. Stripe shows the box only
  when its Dashboard has a terms of service URL (Settings > Business > Public details): set it to `<APP_BASE_URL>/terms`.
- Receipts: turn on Stripe's emails for successful payments and for invoices. A credits top-up also makes an invoice
  (`invoice_creation`), which a business buyer needs for its VAT; Stripe charges a small fee per invoice. Top-ups ask
  the card for 3D Secure whenever it supports it, because credits are spent on the panel's key at once.
- The seller: `COMPANY_NAME`, `COMPANY_ADDRESS`, `COMPANY_CVR`, `CONTACT_EMAIL` and `HOSTING_PROVIDER` fill in
  `/terms`, `/privacy`, `/refunds` and `/contact` (`lib/operator.ts`), which every public page links in its footer.
  A missing value shows as `[COMPANY_NAME]` and so on. The pages are written for a Danish VAT-registered seller
  selling to consumers in the EU; another seller has to rewrite them.

Deleting an account is by email request for now (`/privacy` promises it within 30 days). First delete the user's
servers and assets the way the dashboard does (their routes), so their files leave R2
(`servers.owner_id` does not cascade, and asset rows cascade without their R2 objects); then delete the `users` row,
which takes their memberships, tokens, chats, API keys, Minecraft links and credit ledger with it; then the user in
Auth0. Stripe keeps the invoices and payments, which are the accounting records the privacy policy keeps for 5 years.

Withdrawals and refunds follow `/refunds`: a consumer who withdraws within 14 days of a top-up gets back the unused
part of it, and within 14 days of first subscribing gets Pro's payment back less the days it was active. Refund the
amount in Stripe (a partial refund of the charge); for a top-up the webhook takes the refunded credits off the balance.

## History

Every edit job reads the blocks it will touch before it starts and again when it finishes, and stores the
difference in `plugins/AIBuilder/history/`. For each entry, the panel shows:

- a diffstat: blocks added, removed and changed, by block type
- before, after and changes pictures (isometric, top-down or one face)
- the changed blocks with their coordinates
- **Revert**: puts the old blocks back as a new job. Blocks that something else changed after the edit are left
  alone and listed as conflicts, unless you tick "also overwrite later changes". Reverting does not use WorldEdit's
  undo history, so it still works after a restart.

The Pictures card on history entries and drafts also offers **3D (interactive)** on wider screens. It draws real
Minecraft block models and textures, with Before / After / Changes modes, coloured change overlays, an only-changed
filter, a cut-height slider and click-to-inspect coordinates. PNG views remain the default. The 3D view needs WebGL 2
and the server's reported Minecraft version. The renderer rebuilds the scene and re-parses resources for each control
change, so large regions can redraw slowly.

**Distribution review:** SchematicWebViewer 5.0.1 is MIT, but its bundled SchematicJS 0.10.0 dependency declares
GPL-3.0. Resolve the resulting distribution/source and third-party notice requirements before shipping this viewer;
the viewer's MIT label alone does not establish that the whole dependency chain is permissively licensed.

Settings live under `history:` in the plugin's `config.yml`:

| Setting | What it does |
| --- | --- |
| `enabled` | Turns history on or off |
| `max-volume` | Edits larger than this are logged without a diff |
| `keep`, `max-mb` | Limits on the number of entries and their size; the oldest entries go first |
| `reads-per-tick` | How many blocks a snapshot reads per tick, so large edits don't lag the server |
| `max-render-volume` | Largest region the panel will draw for one entry |

Limits:

- Only block states are recorded. Sign text, chest contents, item frames and armor stands (`decorate`) are not.
- While nobody is online, edits are the console's, and WorldEdit's undo steps for them are freed after an hour without
  edits (`limits.undo-idle-minutes`). `undo` then says so; revert those edits from the history here.
- Calls to the `undo` tool are not recorded (with review on, undo only changes the draft).
- Two edits running at the same time over the same blocks each see the other's changes.

### History in R2

When R2 is configured, the panel answers a plugin's `hello` with `{"t":"welcome","archive":true}`, and the plugin then
archives every history entry (see `RelayProtocol` for the frames):

1. When a job is recorded, the plugin writes, beside the diff, the 3D view's blocks and the default pictures (isometric,
   from the south-east), made from the job's own snapshot, so this costs no extra world read.
2. It asks for upload URLs, PUTs the files straight to R2 (it never holds R2 keys), then sends the entry's detail.
   The panel checks the files are there, stores the detail in MySQL and drops the oldest entries over 5,000 or 2 GB per
   server. The plugin then deletes its copies of the blocks and pictures, and keeps the diff for revert.
3. Entries recorded before the server was connected, or while it was disconnected, are uploaded on the next connection,
   with their diff only.

The dashboard then lists history and shows each entry, its default pictures and its 3D view from the archive, also
while the server is offline. Other picture views still come from the live server. Reverting needs the server online;
if the server no longer keeps the entry, the panel sends the archived entry and diff with the request.

Deleting a server deletes its rows and everything under `servers/<id>/` in R2.

### Minecraft client jars

The 3D view takes block models and textures from the Minecraft client jar for the server's version. The panel
downloads each version from Mojang once, checks it against Mojang's SHA-1 and keeps it in R2 under
`minecraft/client/`; it serves it only to signed-in users, and no Minecraft assets are bundled with AIBuilder. The
browser also caches the jar (roughly 30 MB, depending on the version). Servers before 1.13 use the 1.13.2 client's
models for their translated block states.

The pictures the plugin renders use none of this. Their block textures ship in the plugin jar and come from Pixel Perfection
Fidelity and Pixel Perfection Legacy, both based on XSSheep's Pixel Perfection and licensed CC BY-SA 4.0
(`TEXTURES-LICENSE.txt` in the jar; the terms page credits them). Each is shifted to the mean colour its
block has in the game, so the AI picks a palette by true colours; the patterns are the pack's.

## Map

**Map** on a server's page shows a top-down map of each of its worlds: drag to move, scroll or pinch to zoom, from
one pixel per 64 blocks up to 24 pixels per block. Spawn, online players and `/aibuilder mark` markers are on it.

The plugin draws it from the world's region files on disk (`region/r.<x>.<z>.mca`, every format from 1.8 to 26.x), on
its own low-priority threads, so viewing the map never loads a chunk into the server and never touches the main thread
for unedited chunks. One region (512x512 blocks) takes about 50 ms. A zoom-0 tile is one region; each zoom level
halves four tiles into one, up to 64x64 regions per tile. The nether is drawn below its bedrock roof.
Since 26.1 worlds keep their chunks in `dimensions/<namespace>/<name>/region`; when an upgraded world still has its
old folder too, the map reads whichever the server wrote to last. The side panel shows which folder that is.

Tiles are versioned by their region file's time stamp. The plugin caches them in `plugins/AIBuilder/map/` and draws a
tile again only when its region changes; the panel keeps them in memory (`MAP_CACHE_MB`, default 64) and the browser
caches each version for good, so a tile crosses the relay once per change. Region files lag behind the world until the
server saves, so chunks an edit job changed are drawn from a snapshot of the loaded chunk until it unloads: Claude's
builds show at once, players' changes after the next autosave. While a server is offline the panel shows the last map
it saw.

**Mark area** (builders): click two opposite corners on the map (drag between the clicks to move it) or drag across the area, then name it and say what should go there. Claude sees areas
in `get_context` with their notes and can use `"@name"` wherever a region goes. The height runs from the lowest ground
in the area to 32 blocks above the highest, unless you give one. Areas live in the plugin's `areas.json` and share
their names with markers.

Settings under `map:` in the plugin's `config.yml`: `enabled` (default true) and `threads` (default 2).

## Lessons

A lesson is a short rule (at most 160 characters) that Claude reads in `get_context` at the start of every session
on a server. Lessons apply as soon as they are saved; there is no approval step.

- After an admin rejects a draft or reverts an edit on the panel, the panel asks "Do you want to give feedback on this
  build?". The text (at most 300 characters) reaches Claude once, in `get_context` as `feedback`, with the draft or
  entry id. With **Remember this for future builds** (ticked by default) it is also saved as a lesson. Skip asks
  nothing more; rejects and reverts in the game or by Claude never ask.
- **Changed since** on a history entry shows what people changed in the blocks it placed since (substitutions,
  removals and changed block states, with pictures and the 3D view on request), while the server is online and still
  keeps the entry. Admins and the owner can save it as a lesson linked to the entry, starting from a sentence made
  from the largest change.
- In the background, when a Claude Code session starts (at most every ten minutes), the plugin checks up to five of
  Claude's builds from the last seven days that were not checked in the last day, one at a time, and stops when the
  server is short of memory. Claude hears of what people changed once, in `get_context` as `corrections`.
- Claude saves its own lessons with the `lesson` tool, which is not in the tool list Claude gets every session. It
  may only save one from a correction or from feedback it was given: `entry` names that history entry or draft.
- **Lessons** on a server's page lists them with where they came from (feedback, Claude or written there), who wrote
  them and the build they came from. Every member sees them, and lessons nobody has seen yet are marked new until
  someone opens the page. Admins and the owner add, edit and delete them.
- New tracked builds keep a compressed after-snapshot locally, including a one-block shell when it fits under
  `history.max-volume`. **Changed since** also finds blocks added into originally empty cells directly touching
  the build. Later recorded edits and natural changes are excluded. These are candidates, not proof of intent;
  review them before making a rule. Older builds without snapshots still compare their original changed cells.
  Snapshot bytes count toward `history.max-bytes` and are deleted when their entry is pruned.
- **Correction rate** on the server page charts up to 200 retained tracked Claude builds, oldest to newest.
  Unchecked builds are distinct from checked zeroes. The overall rate is weighted by the number of original
  changed cells; nearby additions are separate and cannot push the rate above 100%. Viewing the chart reads
  stored measurements only, never world chunks. The server must be online; archive metadata is not a live check.
- A lesson naming both block types in a source substitution shows **May not be working** when that substitution
  recurs in two distinct later checked Claude builds in the same world. Builds must have started after the lesson
  was saved or edited; marking it seen does not reset this period. The warning links to up to five builds for
  review, never edits or deletes a lesson automatically, and cannot assess missing source entries or arbitrary prose.
- A server keeps at most 12. A new lesson then replaces the oldest one Claude wrote; when people wrote every one,
  Claude's is refused and a person's replaces the oldest.

Lessons and pending feedback live in the plugin's `lessons.json`, beside `areas.json`. A plugin from before lessons
answers the Lessons page with "too old"; update it with the jar from the panel.

## Assets

**Assets** (top bar) is a user's own library of saved pieces: a window, a pillar, a tree. Assets belong to the account,
not to a server, so they can be placed on every server where the user is a builder.

- **Save as asset** on a server's map (builders): click two corners, then give a name (a-z, 0-9, `_`, `-`, as for
  saved blueprints), a description, tags and the height. The height starts from the area the box lies in, if any. The
  panel reads the blocks through the same `draft export` frame as promote, so `promote.max-volume` limits it, and it
  saves the world as it is, not an open draft. A region that is only air is refused.
- The Assets page shows each asset with its size, block count and the Minecraft version it was saved on, a 3D view in
  the asset's own coordinates, and Share, Edit, Delete and **Place…**, which puts it into a draft on a chosen server,
  world and corner through the `draft import` frame (as promote does). Nothing is placed until that draft is approved.
  Assets others shared with a server you build on show their owner and only 3D view and Place.
- Other Minecraft versions: **Place…** warns when the asset was saved on a newer version than the chosen server
  reports, or when either version is unknown (`lib/mcVersion.ts`). The warning is advisory; the import still refuses
  block states the server does not have unless **leave out blocks that server does not have** is ticked, and then the
  dialog lists the states it left out (the first 20 and a count) before opening the draft. Those cells keep what is in
  the world. Only states the server does not know are caught: nothing is renamed or remapped, and a state that exists
  on both versions but means something else on the older one is placed as it is.
- **Upload .schem** on the Assets page (any signed-in user, no server role): a WorldEdit `.schem` of at most 8 MB, with
  a name (prefilled from the file name), description and tags as above. See "Upload a .schem" below.
- Limits per user: 200 assets and 256 MB (`lib/server/assets.ts`). Each asset is at most 2,000,000 blocks and 5 MB
  of compressed region data, whether saved on the panel or by Claude. Nobody can see, change or place another user's
  asset unless it is shared with a server they build on (see "Share an asset with a server" below); saving and
  placing need the builder role on the server, as promote does.
- Storage: one MySQL row per asset (`assets`), and in R2 under `users/<user>/assets/<id>/` the export frame's data
  (`region.bin`, which the import frame takes back) and the 3D view's blocks (`blocks.json.gz`). The export leaves out
  properties that equal a block's default, so the browser fills them in from the client jar's blockstates for the 3D
  view; a wrong guess changes only how the preview draws a block, never what is placed. Migration
  `006_asset_usage.sql` adds `last_used_at`, which orders the list Claude sees.

### Anchor and facing

An asset can say where it attaches and which way it faces, so Claude can put a window on any wall with `paste` `at` +
`facing` instead of working out its lowest corner.

- **Anchor**: one cell of the asset, zero-based from its lowest corner (`0 0 0` to size − 1), e.g. the window's bottom
  middle block in the wall. **Facing**: `north`, `south`, `east`, `west`, `up` or `down`, the way the asset faces away
  from the wall or floor it attaches to.
- Both are optional and independent; each is null when not set. Every asset saved before anchors existed and every
  uploaded `.schem` has neither: nothing is invented for them (migration `007_asset_anchor.sql` adds nullable
  `anchor_x`, `anchor_y`, `anchor_z` and `facing`), so they keep placing by their lowest corner.
- **Save as asset** starts the anchor at `0 0 0` and the facing at none; clear the anchor to save without one. The
  map does not know which way the player looks, so the facing is never guessed, and the region is not read until Save,
  so there is no 3D view to click there. **Edit** sets, changes or clears both on any asset, uploads included
  (`PATCH /api/assets/<id>` with `anchor: [x,y,z] | null`, `facing: string | null`); on a wide enough screen, and when
  the asset's Minecraft version is known, it shows the asset in 3D, and clicking a block there makes it the anchor.
- The card lists both. The 3D view (on the page and in Edit, as typed) outlines the anchor cell in blue, drawn over
  the blocks so it shows even inside the asset, and a blue arrow sticks out of it the way the asset faces (up/down point
  up/down); with a facing but no anchor the arrow starts at the middle of that side of the asset.
- **Place…** on an asset with an anchor asks where the **anchor position** goes (the default) or the **lowest corner**,
  and sends corner = position − anchor (`lib/anchor.ts`); without an anchor it takes the lowest corner as before. It
  never turns the asset: the draft import (`draft import` → `Drafts#importRegion`) pastes with rotation 0 and has no
  rotation argument, so the asset goes in as saved, facing its stored way. Turning to a facing is Claude's `paste`
  `at` + `facing` only.
- The relay's asset `get` answer carries `anchor` and `facing` when set; older plugins ignore them. The relay `save`
  accepts them too, though the plugin does not send them. The `get_context` listing leaves them out (its size cap).

### Share an asset with a server

**Share…** on one of your own assets lists the servers where you are a builder, admin or owner. Sharing with one lets
every member there with at least the builder role use the asset without copying it: they see it on their Assets page
(with your name, under **Shared with me**), open its 3D view, place it into a draft on that server, and Claude can
paste it there by name. Viewers cannot. `GET`, `POST {server}` and `DELETE ?server=` on `/api/assets/<id>/shares`
do the same from a script; migration `008_asset_shares.sql` adds the `asset_shares` table.

- It stays your asset: only you share, unshare, rename, describe or delete it, and it counts against your quota alone;
  using a shared asset costs a recipient nothing. A recipient's place or paste does not reorder your list.
- A share counts only while both you and the member using it have the builder role or above on that server. Lose it
  (or leave) and the share stops working until you have it again; it still shows in your Share dialog so you can
  remove it. Unsharing, deleting the asset, or deleting the server or your account takes it away at once.
- Placing a shared asset works only into a draft on a server it is shared with, never on another server the recipient
  builds on.
- Names for `paste name=` (which has no owner part): the caller's own asset wins. Otherwise, if exactly one asset of
  that name is shared with this server, that one is used; if several owners shared one of the same name, the paste
  fails with a message naming them, rather than picking one. `get_context` lists the caller's own assets first, then
  shared ones (marked `by` with a short form of the owner's name), still at most 30 in all; a shared name hidden by an
  own asset is left out.
- Security: the plugin's asset requests carry the per-call grant as before. The panel takes the caller from the grant
  and the server from the relay socket, checks the builder role there again, and serves a shared asset only if it is
  shared with that very server. The download URL is signed for the owner's file, valid for 60 seconds as before.
  `save` and `check` stay in the caller's own library.

### Upload a .schem

`POST /api/assets/upload` takes a multipart form with `file`, `name`, `description` and `tags` (comma-separated) and
answers 201 with the asset. The file is parsed on the panel (`lib/server/schem.ts`) and saved through the same code as
an asset saved from a server, so quota, name, ownership and the 3D view work the same and the asset can be placed or
pasted by Claude like any other.

- Supported: Sponge schematic versions 2 and 3, which WorldEdit 7 writes. Refused, each with its own message: MCEdit
  `.schematic`, Sponge version 1, Litematica, and anything that is not gzipped NBT.
- Only block states are kept; block entities (sign text, chest contents), entities and biomes are dropped. The
  schematic's `Offset` is ignored: the asset starts at 0 0 0, in the same orientation as a saved region. States lose the
  `minecraft:` namespace; other namespaces stay as written; `cave_air` and `void_air` become `air`.
- The Minecraft version comes from `DataVersion` through a table of releases (1.13 to 1.21.10, and 26.3). Any other
  data version is stored as unknown, so the 3D view is not shown for it.
- Bounds, since the file comes from a browser: 8 MB uploaded (by `Content-Length` before reading, while reading and
  after), 64 MB unpacked, the asset limits (2,000,000 blocks, 5 MB of region data), 65,536 palette entries, 256
  characters per state, NBT nested at most 64 deep. Lengths in the file are checked against the bytes left before
  anything is read from them. A palette index the palette lacks, block data shorter or longer than the region, and
  data after the end are refused. Next.js buffers request bodies through the proxy up to 10 MB, above the 8 MB bound.

### Assets in Claude's calls

Every MCP and REST call through `/s/<server>/` carries the account of its access token, so Claude and SDK scripts use
that account's library on every server where it is a builder.

- `get_context` lists the caller's 30 most recently used assets: name, size and description cut to 80 characters,
  then, while there is room, those shared with this server, with `by` (the owner's name, at most 16 characters) and
  the description cut to 56 characters, so a shared entry is no longer than an own one.
  If the library cannot be reached, it says so in `assets_error` and the rest of the context is still returned.
- `paste` with `name=` looks in the server's saved blueprints first, then in the caller's library, then in the assets
  shared with this server (see "Share an asset with a server").
- A library asset may hold block states this server does not have (it was saved on a newer version). `paste` leaves
  those cells as they are in the world and places the rest; the result names them in `skipped` (a missing block by
  its name, a bad property value by the whole state; at most 10, sorted, with `skipped_total` when there are more).
  An asset with nothing but such states and air is refused. Blueprints Claude writes, saved blueprints and files are
  still refused as a whole on an unknown state. As in the panel, nothing is remapped.
- `paste` takes `origin` (the lowest corner after `rotation`) or `at`, the world position of the asset's anchor. With
  `at`, `facing` (instead of `rotation`) turns the asset from its stored facing: quarter turns clockwise seen from
  above, as WorldEdit's `//rotate`, and the anchor cell turns with it. Only `north`, `east`, `south` and `west` turn:
  an asset that faces `up` or `down` takes only its own facing (there is no vertical flip), and a horizontal one
  cannot be made to face up or down. `facing` on a blueprint without a stored facing is refused with a pointer to
  `origin` + `rotation`; `at` on one without an anchor places its lowest corner there, like `origin`.
- `save_blueprint` (with an optional `description`) saves to the caller's library only, never on the server. A save
  that fails, for example on quota or a taken name, is not saved on the server instead.
- Ownership: for each tool call the panel gives the plugin a random grant that ends with the call (at most 6 minutes).
  The plugin's asset requests carry the grant, and the panel takes the owner from it and checks the builder role
  again; a user id sent by the plugin is never trusted.
- Saves go up the relay as base64. A paste fetches a download URL from R2 that is valid for 60 seconds; the plugin
  checks the file's SHA-256. There is no per-user download rate limit.
- Cache: `plugins/AIBuilder/asset-cache/<user>/`, at most 128 MB per server in all (oldest files go first), not
  configurable. Files are named by asset id and SHA-256, never by name, so a renamed or replaced asset, or another
  owner's of the same name, never reuses old bytes. Every paste asks the panel again before using a cached file, so a
  deleted or unshared asset cannot be pasted.
- Without R2 there is no library: the relay `welcome` frame carries `assets: false` and calls carry no grant. Calls
  then work as they do without the panel: `save_blueprint` saves on the server, `paste` with `name=` looks only in the
  server's saved blueprints, and `get_context` has neither `assets` nor `assets_error`. A library that exists but
  fails (quota, taken name, storage error, expired grant) still fails the call and is never replaced by a server save.
- Compatibility: the new frame fields are additive and the protocol version is unchanged. A new plugin with an older
  panel gets no account, so it behaves as before (server blueprints only). An older plugin with a new panel ignores
  the grant and never uses the library.

### Save assets in game

A player saves a WorldEdit selection into their own library from the game, and lists that library, after linking their
Minecraft account to their panel account once.

1. **Link.** On the panel, **Access tokens** (top bar) → **Minecraft account** → **Make a link code** shows a command
   such as `/aibuilder link ABCD-EFGH`. Type it in game, within ten minutes, on a server where you are a builder. The
   card then lists the linked player (name and UUID) with **Unlink**.
2. **Save.** Select a region with WorldEdit and run `/aibuilder asset save <name> [description]`. The asset is saved
   as if Claude had saved it with `save_blueprint`: the same name rules, quota, 2,000,000-block and 5 MB limits, and
   the server's `max-read-volume`. The world is read through the plugin's large-read queue and memory check, and the
   panel checks the name and quota before any chunk is loaded. A selection that is not a cuboid saves its bounding
   box. The save reads the world as it is, as players see it and as the panel's **Save as asset** reads it: with review
   on, an open draft is left out (unlike `save_blueprint`, which saves what Claude sees, draft included). A selection
   over either limit is refused at once, before the panel is asked.
3. **List.** `/aibuilder asset list` shows the library in chat, as `get_context` lists it for Claude: your own assets
   first, then those shared with this server ("shared by" names the owner), each with its size and the start of its
   description. Chat shows at most 15; the rest are on the **Assets** page.
4. **Unlink.** `/aibuilder unlink` in game (on a server where the linked account is a member), or **Unlink** on the
   panel.

Rules:

- The commands need the `aibuilder.asset` permission (default: op; give it to your builders with a permissions plugin)
  and a player. Everything else under `/aibuilder` still needs `aibuilder.admin`. Tab completion offers only the
  subcommands the sender may run.
- Every refusal is one line that says what to do: link first (it names the panel page), get the builder role, pick
  another name, free some quota, select a smaller region, or ask the server's owner to update or set up the panel.
- A link is global: one Minecraft account belongs to at most one panel account, and an account links at most five.
  It is not tied to the server it was made on, but linking, every save and every list need the **builder** role on the
  server the command runs on, checked again each time. A save never falls back to the server's own blueprints: without a link
  it fails and names the panel page and `/aibuilder link`.
- Codes: 8 characters from an alphabet without look-alikes (no I, O, 0 or 1), case, spaces and dashes ignored. Each is
  single use, valid for ten minutes, and spent by its first use, even a refused one. Making a new code cancels the
  unused one. A user can make at most five codes in ten minutes. Only the SHA-256 of a code is stored
  (`minecraft_link_codes`, migration `009_minecraft_links.sql`), and the panel never logs a code. A server can try at
  most twenty codes a minute.
- The server log: Minecraft logs every command a player types, so the plugin installs a Log4j filter
  (`CommandLogFilter`, `LinkCodeMask`) that drops `... issued server command: /aibuilder link <code>` and logs the line
  again as `/aibuilder link ********`. If it cannot (a server without Log4j core), it warns at startup; there, make a
  new code on the panel whenever a link fails, since a code the plugin could not send stays valid.
- Storage: `minecraft_links` (player UUID, user, last-known player name, when linked). Deleting the user deletes its
  links.
- Saves and lists need object storage, like the rest of the library. A panel from before account links answers nothing
  to these frames, so the plugin does not send them: without `links: true` in the relay `welcome`, the commands say the
  panel does not support account linking yet. A panel with links but from before in-game lists refuses the `list`
  operation, and `/aibuilder asset list` says the panel needs an update.

**Trust.** The plugin reports the player's UUID, and the panel cannot check it: a malicious server operator could
claim a linked player's UUID. That only reaches the library of an account that is a builder on that very server
(someone the server's owner chose to let build there), and only to add assets to it and to see the names, sizes and
descriptions it lists (in-game requests cannot fetch, change or delete assets, so no blocks leave the panel). The
server is always the one the relay socket authenticated with its token, never a frame field, and the plugin never names
a user. A server can unlink a UUID only when the linked account is a builder on that
server.

## Drafts: approve edits before they are placed

Turn on review in a server's `plugins/AIBuilder/config.yml` to keep Claude's edits out of the world until someone
approves them:

```yaml
review:
  enabled: true
```

With review on:

- Every edit tool (`fill`, `batch`, `place_blueprint`, `clone`, terrain ops, …) runs through WorldEdit in a dry
  run. Nothing reaches the world: the blocks go into the world's open **draft**, and the result says
  `"placed": false` with the draft id. Other plugins (loggers, region guards) never see the dry run.
- Claude's reads (`read_region`, `check_region`, `render_region`, …) show the world as the draft would leave it, so
  its build-and-check workflow is unchanged. Players see the real world.
- `undo` takes the newest edit out of the draft. `decorate` is refused until the draft is approved, because signs,
  containers and entities would skip the draft.
- The panel shows a "Draft waiting for approval" banner on the server, and a draft page with before/after/changes
  pictures, every edit in it, and the changed blocks. **Approve and place** puts exactly the previewed blocks in the
  world as one job (recorded in the history, so it can be reverted). Blocks changed in the world since the draft was
  made are left alone and listed, unless you tick "also overwrite blocks changed since". **Reject** drops the draft.
- From the server console or in game (permission `aibuilder.approve`): `/aibuilder draft` lists open drafts,
  `/aibuilder draft approve [world] [force]` and `/aibuilder draft reject [world]` decide one.
- Drafts are saved in `plugins/AIBuilder/drafts/` and survive restarts. They stay on the server and are not archived:
  an open draft is working state the plugin's dry runs read from.

| Setting | What it does |
| --- | --- |
| `review.enabled` | Claude's edits go into drafts. It is only in `config.yml`, so it cannot be switched off from the panel |
| `review.max-volume` | Most changed blocks one draft may hold |
| `review.keep` | Approved and rejected drafts kept for the panel |

Drafts need WorldEdit. With FastAsyncWorldEdit, which writes around WorldEdit's world API, every edit is refused
while review is on rather than risk placing it.

## Promote: copy a region between servers

**Copy region to…** on a server page, or **Promote to…** on a history entry or draft, copies a region's blocks from
one server into a draft on another (or the same) server: for example a hole built on a staging server, promoted to the
live one. Nothing is placed on the target until its draft is approved, whether or not review is on there.

- Choose the target server and world, the region, and the target corner (it defaults to the same coordinates).
- **Copy air too** clears what is in the way; untick it to only add blocks.
- Blocks the target server does not have (for example 1.21 blocks going to a 1.12 server) stop the promote with a list,
  or are left out when **leave out blocks the target server does not have** is ticked.
- Only block states are copied: sign text, chest contents and entities are not.
- `promote.max-volume` (default 2,000,000 blocks) limits the region on both servers.
