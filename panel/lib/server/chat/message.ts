import type Anthropic from '@anthropic-ai/sdk';
import { MAX_IMAGES } from '../../chat';
import { HttpError } from '../http-error';

/** What the user sends: the text, pictures to build from, and whether the build is reviewed when it is done. */
export interface Message { text: string; images: { type: ImageType; data: string }[]; review: boolean }
type ImageType = 'image/jpeg' | 'image/png' | 'image/webp';
/** Base64 characters of one picture; the page sends far smaller ones. */
const MAX_IMAGE_CHARS = 3_000_000;

/** A message from a request's body: {"text", "images"?: [{"type", "data"}], "review"?}. */
export function messageOf(b: Record<string, unknown>): Message {
  const images = b.images ?? [];
  if (!Array.isArray(images) || images.length > MAX_IMAGES) throw new HttpError(400, `images must be a list of at most ${MAX_IMAGES}`);
  return {
    text: typeof b.text === 'string' ? b.text : '',
    review: b.review === true,
    images: images.map(i => {
      const type = i?.type, data = i?.data;
      if (!['image/jpeg', 'image/png', 'image/webp'].includes(type)) throw new HttpError(400, 'a picture must be a JPEG, PNG or WebP');
      if (typeof data !== 'string' || !/^[A-Za-z0-9+/]+={0,2}$/.test(data)) throw new HttpError(400, 'a picture must be base64');
      if (data.length > MAX_IMAGE_CHARS) throw new HttpError(413, 'a picture can be at most 2 MB');
      return { type: type as ImageType, data };
    }),
  };
}

/** The message as the Messages API takes it; pictures first, as it reads them best. */
export function contentOf(m: Message): Anthropic.MessageParam['content'] {
  if (!m.images.length) return m.text;
  return [...m.images.map(i => ({ type: 'image' as const, source: { type: 'base64' as const, media_type: i.type, data: i.data } })), { type: 'text', text: m.text }];
}
