// Tells the operator about errors: every console.error also goes to ALERT_WEBHOOK_URL (a Discord or Slack incoming
// webhook), if it is set. An error's own message can hold a player's name, a chat or a token, so it stays in the log;
// the alert has only the log line's fixed text, the kind of error and where in the code it was thrown.

const SAME_MS = 15 * 60_000;
const HOUR_MS = 60 * 60_000;
const MAX_PER_HOUR = 20;

/** The alert for one console.error call, without anything that came from a user. */
export function alertText(args: readonly unknown[]): string {
  const label = typeof args[0] === 'string' ? scrub(args[0]) : 'error';
  const e = args.find((a): a is Error => a instanceof Error) ?? (args[0] instanceof Error ? args[0] : undefined);
  if (!e) return label;
  const code = (e as { code?: unknown }).code;
  const at = /^\s+at .*$/m.exec(e.stack ?? '')?.[0].trim().replace(/\(?(?:file:\/\/)?\/\S*\//, '(') ?? '';
  return `${label}: ${e.name}${typeof code === 'string' || typeof code === 'number' ? ` ${code}` : ''}${at ? ` ${at}` : ''}`.slice(0, 500);
}

/** Drops what may identify someone from a log line: long path segments (ids, invite tokens), tokens and addresses. */
export function scrub(text: string): string {
  return text
    .split('\n', 1)[0]
    .replace(/\S+@\S+/g, '…')
    .replace(/\/[A-Za-z0-9_-]{10,}/g, '/…')
    .replace(/\b(?=[A-Za-z0-9_-]*\d)[A-Za-z0-9_-]{10,}\b/g, '…')
    .slice(0, 200);
}

/** Which alerts to send: the same one at most every 15 minutes, and 20 an hour in all. */
export class AlertGate {
  private readonly last = new Map<string, number>();
  private sent: number[] = [];
  private readonly clock: () => number;

  constructor(clock: () => number = Date.now) {
    this.clock = clock;
  }

  pass(text: string): boolean {
    const now = this.clock();
    for (const [t, at] of this.last) if (at <= now - SAME_MS) this.last.delete(t);
    this.sent = this.sent.filter(t => t > now - HOUR_MS);
    if (this.last.has(text) || this.sent.length >= MAX_PER_HOUR) return false;
    this.last.set(text, now);
    this.sent.push(now);
    return true;
  }
}

/** Starts sending alerts to `url`. Called once, by server.ts. */
export function installAlerts(url = process.env.ALERT_WEBHOOK_URL): void {
  if (!url) return;
  const gate = new AlertGate();
  const log = console.error.bind(console);
  const alert = (args: readonly unknown[]) => {
    const text = alertText(args);
    if (!gate.pass(text)) return;
    // Discord reads "content", Slack "text"; each ignores the other. No @everyone from an error's text.
    fetch(url, {
      method: 'POST',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify({ content: `AIBuilder panel: ${text}`, text: `AIBuilder panel: ${text}`, allowed_mentions: { parse: [] } }),
      signal: AbortSignal.timeout(10_000),
    }).then(r => { if (!r.ok) log(`alerts: the webhook answered ${r.status}`); }, () => log('alerts: the webhook could not be reached'));
  };
  console.error = (...args: unknown[]) => {
    log(...args);
    alert(args);
  };
  // Only watches: what happens to the process stays as it was.
  process.on('uncaughtExceptionMonitor', e => alert(['uncaught exception', e]));
}
