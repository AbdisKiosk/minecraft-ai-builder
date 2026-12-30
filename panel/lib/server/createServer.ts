import { serverRefusal, type Limits } from '../plans';
import { PAYMENT_REQUIRED } from './billing';
import { exec, one, query, transaction } from './db';
import { HttpError } from './http-error';
import { relaySecret } from './relayToken';
import { deriveRelayToken, newSeed, sha256, shortId } from './tokens';

/** Servers one account can own, whatever its plan. */
const MAX_OWNED = 10;

/** Makes a server owned by the user, within their plan's limits, and answers its id and relay token. */
export async function createServer(owner: number, name: string, limits: Limits): Promise<{ id: string; token: string }> {
  const id = shortId(10);
  const seed = newSeed();
  const token = deriveRelayToken(seed, relaySecret());
  await transaction(async c => {
    // The user's row serialises one user's requests, so several at once cannot all fit under the limit.
    await query('SELECT id FROM users WHERE id = ? FOR UPDATE', [owner], c);
    const owned = Number((await one<{ n: number }>('SELECT COUNT(*) AS n FROM servers WHERE owner_id = ?', [owner], c))?.n ?? 0);
    if (owned >= MAX_OWNED) throw new HttpError(409, `you can own at most ${MAX_OWNED} servers`);
    const refused = serverRefusal(limits, owned);
    if (refused) throw new HttpError(PAYMENT_REQUIRED, refused);
    await exec('INSERT INTO servers (id, name, owner_id, token_hash, relay_seed) VALUES (?, ?, ?, ?, ?)', [id, name, owner, sha256(token), seed], c);
    await exec("INSERT INTO memberships (server_id, user_id, role) VALUES (?, ?, 'owner')", [id, owner], c);
  });
  return { id, token };
}
