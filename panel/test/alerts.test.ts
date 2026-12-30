import assert from 'node:assert/strict';
import { test } from 'node:test';
import { AlertGate, alertText } from '../lib/server/alerts.ts';
import { remoteDatabase } from '../lib/server/devGuard.ts';

test('an alert says what failed and where, without what came from a user', () => {
  const e = Object.assign(new TypeError('no player named SecretSteve'), { code: 'ER_DUP_ENTRY' });
  const text = alertText(['POST /api/invites/aibi_abcdefghijklmnop failed', e]);
  assert.match(text, /^POST \/api\/invites\/… failed: TypeError ER_DUP_ENTRY at .*alerts\.test\.ts:\d+/);
  assert.doesNotMatch(text, /Steve|aibi_|\/Users\/|\/home\//);
  assert.equal(alertText(['mail to someone@example.com about k3x9q2m8za']), 'mail to … about …');
  assert.match(alertText([new Error('secret words')]), /^error: Error at /);
});

test('the same alert is not repeated, and there is a limit an hour', () => {
  let now = 0;
  const g = new AlertGate(() => now);
  assert.equal(g.pass('a'), true);
  assert.equal(g.pass('a'), false);
  now = 16 * 60_000;
  assert.equal(g.pass('a'), true);
  let sent = 0;
  for (let i = 0; i < 100; i++) if (g.pass('b' + i)) sent++;
  assert.equal(sent, 18);
});

test('a database elsewhere is recognised', () => {
  assert.equal(remoteDatabase('mysql://u:p@db.example.com:3306/x'), 'db.example.com');
  for (const h of ['localhost', '127.0.0.1', '[::1]']) assert.equal(remoteDatabase(`mysql://u:p@${h}:3306/x`), null);
  assert.equal(remoteDatabase(undefined), null);
});
