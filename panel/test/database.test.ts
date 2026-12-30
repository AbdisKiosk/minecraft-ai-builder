import assert from 'node:assert/strict';
import { registerHooks } from 'node:module';
import { after, before, test } from 'node:test';

// What only a real database shows: that the migrations run, and that requests at the same moment neither get past a
// plan's limits nor block each other. Runs when TEST_DATABASE_URL names an empty database; CI has one.
const url = process.env.TEST_DATABASE_URL;
const options = { skip: url ? false : 'TEST_DATABASE_URL is not set', timeout: 20_000 };

registerHooks({
  resolve(specifier, context, next) {
    try {
      return next(specifier, context);
    } catch (e) {
      if (specifier.startsWith('.') && !/\.[cm]?[jt]s$/.test(specifier)) return next(`${specifier}.ts`, context);
      throw e;
    }
  },
});
if (url) process.env.DATABASE_URL = url;
process.env.STRIPE_SECRET_KEY = 'sk_test_never_used'; // plans are sold, so their limits apply
process.env.RELAY_SECRET = 'test';
(globalThis as any).__aibHub = { emit() {} };

const { exec, one, pool } = await import('../lib/server/db.ts');
const { migrate } = await import('../lib/server/migrate.ts');
const { acceptInvite, revokeInvitesOf } = await import('../lib/server/invites.ts');
const { createServer } = await import('../lib/server/createServer.ts');
const { PLANS } = await import('../lib/plans.ts');
const { newToken, sha256, shortId } = await import('../lib/server/tokens.ts');

const user = async () => (await exec('INSERT INTO users (sub) VALUES (?)', ['test|' + shortId(12)])).insertId;
const count = async (sql: string, id: string | number) => Number((await one<{ n: number }>(sql, [id]))?.n);
async function invite(server: string, by: number): Promise<string> {
  const token = newToken('aibi_');
  await exec('INSERT INTO invites (id, server_id, token_hash, role, created_by, expires_at) VALUES (?, ?, ?, ?, ?, NOW() + INTERVAL 1 DAY)',
    [shortId(10), server, sha256(token), 'builder', by]);
  return token;
}

before(async () => { if (url) await migrate(); });
after(async () => { if (url) await pool().end(); });

test('migrations run once', options, async () => {
  assert.deepEqual(await migrate(), []);
});

test('an account cannot get past its number of servers by asking several times at once', options, async () => {
  const owner = await user();
  const made = await Promise.allSettled(Array.from({ length: 15 }, () => createServer(owner, 'S', PLANS.free.limits)));
  assert.equal(made.filter(r => r.status === 'fulfilled').length, 1);
  assert.equal((made.find(r => r.status === 'rejected') as PromiseRejectedResult).reason.status, 402);
  assert.equal(await count('SELECT COUNT(*) AS n FROM servers WHERE owner_id = ?', owner), 1);
});

test('more invites accepted at once than there are connections all get an answer, within the plan', options, async () => {
  const owner = await user();
  const { id } = await createServer(owner, 'S', PLANS.free.limits);
  const joining = await Promise.all(Array.from({ length: 15 }, async () => ({ token: await invite(id, owner), user: await user() })));
  const answers = await Promise.all(joining.map(j => acceptInvite(j.token, j.user)));
  assert.equal(answers.filter(a => 'server' in a).length, 1);
  assert.equal(await count('SELECT COUNT(*) AS n FROM memberships WHERE server_id = ?', id), 2); // Free: the owner and one more
});

test('an invite works once, and not after its maker lost the right to invite', options, async () => {
  const owner = await user(), admin = await user();
  const { id } = await createServer(owner, 'S', PLANS.studio.limits);
  await exec("UPDATE users SET plan = 'studio' WHERE id = ?", [owner]);
  await exec("INSERT INTO memberships (server_id, user_id, role) VALUES (?, ?, 'admin')", [id, admin]);
  const token = await invite(id, owner), theirs = await invite(id, admin);
  assert.deepEqual(await acceptInvite(token, await user()), { server: id });
  assert.deepEqual(await acceptInvite(token, await user()), { error: 'This invite has already been used.' });
  await revokeInvitesOf(id, admin);
  assert.deepEqual(await acceptInvite(theirs, await user()), { error: 'This invite link is not valid.' });
});
