// The app's entry point: one Node process serves the Next.js pages and API routes, the plugin endpoints under
// /s/<server>/, the plugin jar's download and the plugins' relay WebSocket. Next.js alone can't hold WebSockets,
// hence this custom server.
import nextEnv from '@next/env';
import { createServer } from 'node:http';
import next from 'next';
import { installAlerts } from './lib/server/alerts';
import { onPlanChange } from './lib/server/billing';
import { remoteDatabase } from './lib/server/devGuard';
import { migrate } from './lib/server/migrate';
import { installHub, RELAY, RelayHub } from './lib/server/hub';
import { PLUGIN_JAR_HREF } from './lib/pluginJar';
import { findPluginJar, handlePluginJar } from './lib/server/plugin-jar';
import { installJarSource } from './lib/server/jarSource';
import { handlePluginProxy } from './lib/server/plugin-proxy';

const dev = process.env.NODE_ENV !== 'production';
nextEnv.loadEnvConfig(process.cwd(), dev);

const host = process.env.HOST || (dev ? '127.0.0.1' : '0.0.0.0');
const port = Number(process.env.PORT || 3000);

installAlerts();

const remote = dev ? remoteDatabase(process.env.DATABASE_URL) : null;
if (remote && process.env.ALLOW_REMOTE_DB !== '1') {
  console.error(`Not starting: DATABASE_URL points at ${remote}, and starting the panel runs migrations there. Put a local database in `
    + '.env.development.local, or set ALLOW_REMOTE_DB=1 if you mean it.');
  process.exit(1);
}

const applied = await migrate();
if (applied.length) console.info(`database: applied ${applied.join(', ')}`);

const hub = new RelayHub();
installHub(hub);
onPlanChange(owners => { hub.planChanged(owners).catch(e => console.warn('relay: could not send the new plan', e.message)); });
installJarSource(() => findPluginJar());

const app = next({ dev, hostname: host, port });
const handle = app.getRequestHandler();
await app.prepare();

const server = createServer((req, res) => {
  if (req.url?.startsWith('/s/')) {
    handlePluginProxy(req, res).catch(e => {
      console.error('plugin proxy failed', e);
      if (!res.headersSent) res.writeHead(500, { 'Content-Type': 'application/json' });
      res.end(JSON.stringify({ error: 'internal error' }));
    });
    return;
  }
  if (req.url?.split('?')[0] === PLUGIN_JAR_HREF) {
    handlePluginJar(req, res).catch(e => {
      console.error('plugin jar download failed', e);
      if (!res.headersSent) res.writeHead(500);
      res.end();
    });
    return;
  }
  handle(req, res);
});

// Next attaches its own 'upgrade' listener to this server on the first request (hot reload at /_next/hmr) and leaves
// other paths alone, so only /relay is ours. Handing upgrades to Next here as well would answer each one twice.
server.on('upgrade', (req, socket, head) => {
  if ((req.url || '').split('?')[0] === RELAY.PATH) hub.upgrade(req, socket, head);
});

// How long a client may take to send its request. Waiting for the answer (a tool call can take 150 s) does not count.
server.requestTimeout = 300_000;
server.headersTimeout = 65_000;
server.keepAliveTimeout = 65_000;

server.listen(port, host, () => console.info(`AIBuilder panel on http://${host}:${port} (${dev ? 'dev' : 'production'})`));

for (const signal of ['SIGINT', 'SIGTERM'] as const) {
  process.on(signal, () => {
    hub.closeAll();
    server.close();
    setTimeout(() => process.exit(0), 2000).unref();
  });
}
