import assert from 'node:assert/strict';
import { registerHooks } from 'node:module';
import { test } from 'node:test';
import { gzipSync } from 'node:zlib';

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
for (const k of ['R2_ACCOUNT_ID', 'R2_ACCESS_KEY_ID', 'R2_SECRET_ACCESS_KEY', 'R2_BUCKET']) process.env[k] = 'test';
const { unzipped, uploadUrls } = await import('../lib/server/archive.ts');

test('a small file that unpacks to a huge one is refused', async () => {
  const bomb = gzipSync(Buffer.alloc(4 * 1024 * 1024));
  assert.ok(bomb.length < 10_000);
  await assert.rejects(unzipped(bomb, 1024 * 1024), (e: any) => e.status === 413);
  assert.equal((await unzipped(gzipSync('{"a":1}'))).toString(), '{"a":1}');
});

test('a server gets upload addresses for a limited number of bytes a day', async () => {
  const files = [{ name: 'diff', size: 250 * 1024 ** 2 }];
  assert.match((await uploadUrls('one', 'h1', files)).urls.diff, /servers\/one\/history\/h1\/diff\.gz/);
  await assert.rejects(async () => { for (let i = 0; i < 100; i++) await uploadUrls('one', 'h1', files); }, (e: any) => e.status === 429);
  await uploadUrls('two', 'h1', files); // another server is not affected
});
