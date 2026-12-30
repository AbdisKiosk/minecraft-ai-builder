import assert from 'node:assert/strict';
import { test } from 'node:test';
import { clientAddress, RateLimit, tooMany } from '../lib/server/rateLimit.ts';

test('a key gets its share of a window and starts over in the next one', () => {
  let now = 0;
  const l = new RateLimit(2, 60_000, () => now);
  assert.equal(l.take('a'), 0);
  assert.equal(l.wait('a'), 0);
  assert.equal(l.take('a'), 0);
  assert.equal(l.take('b'), 0, 'another key is not affected');
  now = 15_000;
  assert.equal(l.take('a'), 45);
  assert.equal(l.wait('a'), 45);
  now = 60_000;
  assert.equal(l.wait('a'), 0);
  assert.equal(l.take('a'), 0);
});

test('a cost that does not fit is refused and not counted', () => {
  const l = new RateLimit(100, 1000, () => 0);
  assert.equal(l.take('s', 60), 0);
  assert.equal(l.take('s', 60), 1);
  assert.equal(l.take('s', 40), 0);
});

test('made-up keys do not grow the table without end', () => {
  const l = new RateLimit(1, 60_000, () => 0);
  for (let i = 0; i < 25_000; i++) l.take('k' + i);
  assert.ok((l as any).windows.size <= 10_000);
});

const req = (peer: string, forwarded?: string) => ({ socket: { remoteAddress: peer }, headers: forwarded ? { 'x-forwarded-for': forwarded } : {} }) as any;

test('the address is the one the proxy saw, never one the caller wrote', () => {
  assert.equal(clientAddress(req('10.0.1.5', '1.1.1.1, 203.0.113.9')), '203.0.113.9');
  assert.equal(clientAddress(req('::ffff:172.18.0.2', '203.0.113.9')), '203.0.113.9');
  assert.equal(clientAddress(req('198.51.100.7', '1.1.1.1')), '198.51.100.7', 'not behind a proxy: the header proves nothing');
  assert.equal(clientAddress(req('127.0.0.1')), '127.0.0.1');
});

test('the refusal says when to try again', () => {
  assert.equal(tooMany(45), 'too many requests; try again in 45 seconds');
  assert.equal(tooMany(600), 'too many requests; try again in 10 minutes');
});
