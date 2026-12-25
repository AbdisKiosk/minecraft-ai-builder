import type Anthropic from '@anthropic-ai/sdk';
import { REVIEW_MARK } from '../../chat';
import type { Region, ToolAnswer, TurnDeps } from './agent';

// The review after a build: a second look by the same model with a clean context, so it judges the pictures and not
// its own plan. It has no tools; the panel takes the pictures. What it wants fixed goes back into the chat once.

/** A build wider than this shows nothing useful in one picture, so it is not reviewed. */
const MAX_SIDE = 160;
/** Requests the builder may use to fix what the review found. */
export const FIX_ROUNDS = 12;

const REVIEWER = `You review a Minecraft build from pictures and check results. You did not build it. Judge it against what was asked for:
- silhouette and proportions (more than a box? roof about as tall as the walls?)
- depth and texture of walls, even window rows, a door that is easy to find
- palette: base, wall, trim and roof differ clearly, no stray blocks
- roof closed and overhanging, nothing floating or cut off
- how it sits in the ground, and whether anything is around it
Facts from check_region are given as text: include the ones that matter, ignore what the style wants (a modern house may have plain walls). Ignore terrain and buildings that were there before.

Answer with at most six fixes, the most visible first, one per line starting with "- ". Each names a place (coordinates or a side such as "south wall") and the exact change. No praise, no general advice. If nothing is worth changing, answer only NONE.`;

/** One box around both, for the edits of a turn. */
export function join(a: Region | null, b: Region): Region {
  if (!a) return b;
  return [Math.min(a[0], b[0]), Math.min(a[1], b[1]), Math.min(a[2], b[2]), Math.max(a[3], b[3]), Math.max(a[4], b[4]), Math.max(a[5], b[5])];
}

export interface ReviewInput {
  /** What the user asked for in this turn. */
  wish: string;
  built: Region;
  /** The side the door is on, when a building op said so: the picture of the front. */
  front: string;
  model: string;
  params: Record<string, unknown>;
  /** Whether the model can look at pictures. */
  images: boolean;
  signal: AbortSignal;
}

/** The message that sends the review's fixes back to the builder, or null when there is nothing to fix or to look at. */
export async function review(input: ReviewInput, deps: Pick<TurnDeps, 'ask' | 'callTool'>): Promise<string | null> {
  const [x1, y1, z1, x2, y2, z2] = input.built;
  if (x2 - x1 >= MAX_SIDE || z2 - z1 >= MAX_SIDE) return null;
  const region = [x1 - 2, y1 - 1, z1 - 2, x2 + 2, y2 + 2, z2 + 2];
  const content: Anthropic.ContentBlockParam[] = [{ type: 'text', text: `Asked for:\n${input.wish}\n\nBuilt in ${JSON.stringify(input.built)} (x1,y1,z1,x2,y2,z2; +x east, +z south).` }];
  const add = (title: string, answer: ToolAnswer) => {
    if (answer.isError) return false;
    content.push({ type: 'text', text: title });
    if (typeof answer.content === 'string') content.push({ type: 'text', text: answer.content });
    else for (const b of answer.content ?? []) if (b.type === 'text' || b.type === 'image') content.push(b);
    return true;
  };
  let seen = add('check_region:', await deps.callTool('check_region', { region }));
  seen = add('check_region checks=design:', await deps.callTool('check_region', { region, checks: 'design' })) || seen;
  if (input.images) {
    for (const [title, view] of [
      ['From the south-east:', { view: 'iso', corner: 'se' }], ['From the north-west:', { view: 'iso', corner: 'nw' }],
      [`The ${input.front} side:`, { view: input.front }],
    ] as const) {
      if (input.signal.aborted) return null;
      seen = add(title, await deps.callTool('render_region', { region, size: 'medium', ...view })) || seen;
    }
  }
  if (!seen || input.signal.aborted) return null;
  const answer = await deps.ask({ max_tokens: 8000, ...input.params, model: input.model, system: REVIEWER, messages: [{ role: 'user', content }] } as Anthropic.MessageCreateParamsNonStreaming, () => {}, input.signal);
  const text = answer.content.map(b => (b.type === 'text' ? b.text : '')).join('').trim();
  const fixes = text.split('\n').map(l => l.trim()).filter(l => /^[-*•\d]/.test(l)).slice(0, 6);
  if (!fixes.length) return null;
  return `${REVIEW_MARK}\n${fixes.join('\n')}`;
}

/** What the builder is told along with the fixes; the page shows only the fixes. */
export const FIX_RULE = 'This is an automatic review of your build, not a message from the user. Make the fixes that are right for what the user asked, in as few build calls as you can, check the result once, and then tell the user in a sentence or two what you improved. Do not redo what works.';

/** The side a building op put its door on. */
export function frontOf(input: unknown): string | null {
  const ops = (input as { ops?: unknown } | null)?.ops;
  for (const op of Array.isArray(ops) ? ops : []) {
    if (op && typeof op === 'object' && op.op === 'building') return ['north', 'east', 'south', 'west'].includes(op.door) ? op.door : 'south';
  }
  return null;
}
