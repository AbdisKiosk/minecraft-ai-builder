import type { NextRequest } from 'next/server';
import { pool } from '../../../lib/server/db';

export const dynamic = 'force-dynamic';

const TIMEOUT_MS = 3000;
const KEEP_MS = 2000;
let last: { ok: boolean; at: number } | null = null;

/**
 * For an uptime check: 200 while the panel and its database answer, else 503. With ?live it says only that the process
 * runs, which is what the container's own check wants: restarting the panel does not repair a database.
 */
export async function GET(req: NextRequest): Promise<Response> {
  if (req.nextUrl.searchParams.has('live')) return Response.json({ ok: true });
  // Anyone may ask, so the database is asked at most once in two seconds.
  if (!last || last.at < Date.now() - KEEP_MS) last = { ok: await databaseAnswers(), at: Date.now() };
  return Response.json({ ok: last.ok, database: last.ok }, { status: last.ok ? 200 : 503, headers: { 'Cache-Control': 'no-store' } });
}

async function databaseAnswers(): Promise<boolean> {
  let timer: NodeJS.Timeout | undefined;
  const late = new Promise<false>(resolve => { timer = setTimeout(() => resolve(false), TIMEOUT_MS); });
  try {
    return await Promise.race([pool().query('SELECT 1').then(() => true, () => false), late]);
  } catch {
    return false; // DATABASE_URL is not set
  } finally {
    clearTimeout(timer);
  }
}
