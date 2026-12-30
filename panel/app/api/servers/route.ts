import { limitsFor } from '../../../lib/server/billing';
import { createServer } from '../../../lib/server/createServer';
import { hub } from '../../../lib/server/hub';
import { baseUrl, body, HttpError, json, limited, requireUser, route } from '../../../lib/server/route';
import { relayConfig, serverViews } from '../../../lib/server/views';

export const GET = route(async () => {
  const user = await requireUser();
  return json({ servers: await serverViews(user.id) });
});

/** Makes a server owned by the caller; answers with its relay settings (the plugin download carries them too). */
export const POST = route(async req => {
  const user = await requireUser();
  limited(user, 'createServer');
  const b = await body(req);
  const name = typeof b.name === 'string' ? b.name.trim() : '';
  if (!name || name.length > 64) throw new HttpError(400, 'give a name of 1 to 64 characters');
  const { id, token } = await createServer(user.id, name, await limitsFor(user.id));
  hub().emit({ type: 'access', users: [user.id] });
  return json({ id, name, relay: relayConfig(baseUrl(req), token) }, 201);
});
