import type { IncomingMessage } from 'node:http';

// How often one caller may do something that costs the panel or its providers. Counts are kept in memory: the panel is
// one process, and a restart may forget them. No imports from the rest of the panel, so tests can load it alone.

const MINUTE = 60_000, HOUR = 60 * MINUTE, DAY = 24 * HOUR;

/** At most `max` (calls, or bytes for archiveBytes) in each window of `windowMs`, per key. */
export const LIMITS = {
  /** Wrong or missing tokens at /s/ and /relay, per address. Generous: a game host can run many servers on one. */
  badToken: { max: 120, windowMs: MINUTE },
  /** Tool calls through /s/<server>/, per user and server. A busy build script makes a few a second. */
  tool: { max: 1200, windowMs: MINUTE },
  /** History files a server may upload, in bytes. The archive keeps 2 GB of them. */
  archiveBytes: { max: 20 * 1024 ** 3, windowMs: DAY },
  /** The rest are per user. */
  createServer: { max: 20, windowMs: HOUR },
  invite: { max: 60, windowMs: HOUR },
  saveAsset: { max: 60, windowMs: 10 * MINUTE },
  placeAsset: { max: 60, windowMs: 10 * MINUTE },
  promote: { max: 30, windowMs: 10 * MINUTE },
  pluginJar: { max: 20, windowMs: 10 * MINUTE },
  clientJar: { max: 30, windowMs: 10 * MINUTE },
  checkKey: { max: 10, windowMs: 10 * MINUTE },
  checkout: { max: 20, windowMs: 10 * MINUTE },
  chat: { max: 100, windowMs: 10 * MINUTE },
} as const;
export type LimitName = keyof typeof LIMITS;

/** Keys kept before the finished windows are swept out. */
const SWEEP_AT = 10_000;

export class RateLimit {
  private readonly windows = new Map<string, { ends: number; used: number }>();
  private readonly max: number;
  private readonly windowMs: number;
  private readonly clock: () => number;

  constructor(max: number, windowMs: number, clock: () => number = Date.now) {
    this.max = max;
    this.windowMs = windowMs;
    this.clock = clock;
  }

  /** Counts `cost` against the key. Answers 0 when it is allowed, else the seconds until it may try again. */
  take(key: string, cost = 1): number {
    const now = this.clock();
    let w = this.windows.get(key);
    if (!w || w.ends <= now) {
      if (this.windows.size >= SWEEP_AT) this.sweep(now);
      this.windows.set(key, w = { ends: now + this.windowMs, used: 0 });
    }
    if (w.used + cost > this.max) return seconds(w.ends - now);
    w.used += cost;
    return 0;
  }

  /** The seconds until the key may try again when it has used up its window, else 0. Counts nothing. */
  wait(key: string): number {
    const now = this.clock();
    const w = this.windows.get(key);
    return w && w.ends > now && w.used >= this.max ? seconds(w.ends - now) : 0;
  }

  private sweep(now: number) {
    for (const [key, w] of this.windows) if (w.ends <= now) this.windows.delete(key);
    // Every window still open: someone is making up keys. Forget the oldest rather than grow without end.
    for (const key of this.windows.keys()) {
      if (this.windows.size < SWEEP_AT) break;
      this.windows.delete(key);
    }
  }
}

const seconds = (ms: number) => Math.max(1, Math.ceil(ms / 1000));

// server.ts and Next's route bundles each load their own copy of this module, so the counts live on globalThis.
const g = globalThis as { __aibLimits?: Map<LimitName, RateLimit> };

export function rateLimit(name: LimitName): RateLimit {
  const all = g.__aibLimits ??= new Map();
  let limit = all.get(name);
  if (!limit) all.set(name, limit = new RateLimit(LIMITS[name].max, LIMITS[name].windowMs));
  return limit;
}

export function tooMany(wait: number): string {
  const text = wait < 120 ? `${wait} seconds` : `${Math.ceil(wait / 60)} minutes`;
  return `too many requests; try again in ${text}`;
}

/**
 * The address a request came from. Behind a reverse proxy the socket is the proxy's (a private address), which adds
 * the address it saw to the end of X-Forwarded-For; earlier entries come from the caller and prove nothing.
 */
export function clientAddress(req: Pick<IncomingMessage, 'headers' | 'socket'>): string {
  const peer = (req.socket.remoteAddress ?? '').replace(/^::ffff:/, '');
  if (!isPrivate(peer)) return peer || 'unknown';
  const header = req.headers['x-forwarded-for'];
  const last = (Array.isArray(header) ? header.join(',') : header ?? '').split(',').pop()!.trim();
  return last || peer || 'unknown';
}

function isPrivate(ip: string): boolean {
  return ip === '' || ip === '::1' || /^(127|10)\.|^192\.168\.|^172\.(1[6-9]|2\d|3[01])\.|^f[cd]/i.test(ip);
}
