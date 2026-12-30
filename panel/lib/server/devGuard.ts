/**
 * The host of a database that is not on this machine, or null when it is local (or the URL cannot be read, which the
 * connection reports). `npm run dev` refuses such a database: starting the panel runs migrations, and an .env.local
 * with production's DATABASE_URL would run unfinished ones there.
 */
export function remoteDatabase(url: string | undefined): string | null {
  if (!url) return null;
  let host: string;
  try {
    host = new URL(url).hostname.toLowerCase();
  } catch {
    return null;
  }
  return ['localhost', '127.0.0.1', '[::1]', 'host.docker.internal'].includes(host) ? null : host;
}
