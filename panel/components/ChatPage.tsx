import { useCallback, useEffect, useLayoutEffect, useRef, useState, type FormEvent, type KeyboardEvent } from 'react';
import { api, message, serverApi } from '../lib/api';
import { applyEvent, DEFAULT_MODEL, DETAILS, MAX_IMAGES, priceText, providerName, SIZES, STYLES, withWishes, type ChatEvent, type ChatItem, type ChatModel, type ChatSource, type ChatSummary, type ChatView } from '../lib/chat';
import { usd } from '../lib/credits';
import { ago, num } from '../lib/format';
import { billingHref, chatHref, draftHref, go, tokensHref } from '../lib/routes';
import type { Server } from '../lib/types';

interface List {
  chats: ChatSummary[];
  /** What can pay for a chat: the providers the user has a usable key for, then 'credits' when the panel sells them. */
  providers: ChatSource[];
  /** The credit balance in micro-dollars; null when the panel sells no credits. */
  credits: number | null;
}

/** The models a chat can use per source; `stale` names providers whose list could not be read just now. */
interface Catalog { models: Partial<Record<ChatSource, ChatModel[]>>; stale: ChatSource[] }

/** The source and model picked for the next message; `model` is what the user typed until it names one. */
interface Pick { provider: ChatSource; model: string }

/**
 * Chat with an AI about one server: it builds through the same tools as Claude Code, on the user's own API key for
 * Anthropic or OpenRouter, or on credits they bought.
 * A turn runs on the panel, so this page only follows it and can be closed meanwhile.
 */
export default function ChatPage({ server, chat }: { server: Server; chat: string | null }) {
  const base = `${serverApi(server.id)}/chats`;
  const [list, setList] = useState<List | null>(null);
  const [view, setView] = useState<ChatView | null>(null);
  const [items, setItems] = useState<ChatItem[]>([]);
  const [running, setRunning] = useState(false);
  const [usage, setUsage] = useState<{ input: number; output: number } | null>(null);
  /** What the running turn has cost in credits so far, in micro-dollars. */
  const [cost, setCost] = useState<number | null>(null);
  const [catalog, setCatalog] = useState<Catalog | null>(null);
  /** Null until the user's keys are known. */
  const [pick, setPick] = useState<Pick | null>(null);
  const [sending, setSending] = useState(false);
  const [reviewing, setReviewing] = useState(false);
  const [error, setError] = useState('');
  /** Bumped to read the chat again: after a message is sent and when a turn ends. */
  const [version, setVersion] = useState(0);

  const loadList = useCallback(() => {
    api<List>(base).then(setList, ex => setError(message(ex)));
  }, [base]);
  useEffect(loadList, [loadList]);
  useEffect(() => {
    api<Catalog>('/api/chat-models').then(setCatalog, ex => setError(message(ex)));
  }, []);

  useEffect(() => {
    setError('');
    if (!chat) {
      setView(null);
      setItems([]);
      setRunning(false);
      setUsage(null);
      setCost(null);
      return;
    }
    let current = true;
    api<ChatView>(`${base}/${encodeURIComponent(chat)}`).then(v => {
      if (!current) return;
      setView(v);
      setItems(v.items);
      setRunning(v.running);
      setUsage(null);
      setCost(null);
      setPick({ provider: v.provider, model: v.model });
    }, ex => { if (current) setError(message(ex)); });
    return () => { current = false; };
  }, [base, chat, version]);

  // Follows the running turn. The stream replays the turn from its start whenever it (re)connects.
  useEffect(() => {
    if (!chat || !view?.running) return;
    const source = new EventSource(`${base}/${encodeURIComponent(chat)}/events`);
    source.onopen = () => { setItems(view.items); setReviewing(false); };
    source.onmessage = ev => {
      const e = JSON.parse(ev.data) as ChatEvent;
      if (e.type === 'usage') setUsage({ input: e.input, output: e.output });
      else if (e.type === 'cost') setCost(e.micros);
      else if (e.type === 'reviewing') setReviewing(true);
      else if (e.type === 'end') {
        source.close();
        setVersion(v => v + 1);
        loadList();
      } else {
        setReviewing(false);
        setItems(now => applyEvent(now, e));
      }
    };
    return () => source.close();
  }, [base, chat, view, loadList]);

  // A new chat starts on the first source the user can pay with, unless they picked another.
  useEffect(() => {
    if (chat || !list) return;
    setPick(now => (now && list.providers.includes(now.provider) ? now
      : list.providers.length ? { provider: list.providers[0], model: DEFAULT_MODEL[list.providers[0]] } : null));
  }, [chat, list]);

  const chosen = pick ? catalog?.models[pick.provider]?.find(m => m.id === pick.model) ?? null : null;

  const send = async (text: string, images: Picture[], review: boolean) => {
    if (!chosen) return false;
    const { provider, id: model } = chosen;
    setSending(true);
    setError('');
    const said = { text, model, review, images: images.map(p => ({ type: p.type, data: p.url.slice(p.url.indexOf(',') + 1) })) };
    try {
      if (chat) {
        await api(`${base}/${encodeURIComponent(chat)}`, { method: 'POST', body: JSON.stringify(said) });
        setVersion(v => v + 1);
      } else {
        const made = await api<{ id: string }>(base, { method: 'POST', body: JSON.stringify({ ...said, provider }) });
        loadList();
        go(chatHref(server.id, made.id));
      }
      return true;
    } catch (ex) {
      setError(message(ex));
      return false;
    } finally {
      setSending(false);
    }
  };

  const stop = () => {
    api(`${base}/${encodeURIComponent(chat!)}/stop`, { method: 'POST' }).catch(ex => setError(message(ex)));
  };

  const remove = async (c: ChatSummary) => {
    if (!confirm(`Delete the chat "${c.title}"? What it built stays in the world and in the history.`)) return;
    try {
      await api(`${base}/${encodeURIComponent(c.id)}`, { method: 'DELETE' });
      loadList();
      if (c.id === chat) go(chatHref(server.id));
    } catch (ex) {
      setError(message(ex));
    }
  };

  const total = view ? { input: view.usage.input + (usage?.input ?? 0), output: view.usage.output + (usage?.output ?? 0) } : null;
  // An open chat keeps its source; a new one can use any source the user can pay with.
  const providers = view ? [view.provider] : list?.providers ?? [];
  const source = view ? view.provider : pick?.provider;
  const balance = list?.credits ?? null;
  const blocked = !list || (chat && !view) ? null
    : view && !list.providers.includes(view.provider) ? (view.provider === 'credits' ? 'chat-credits' : 'chat-key')
    : source === 'credits' && (balance ?? 0) <= 0 ? 'no-credits'
    : !view && !list.providers.length ? 'key'
    : !server.online ? 'offline' : null;
  return (
    <div className="chat-page">
      <aside className="card chat-list">
        <a className="button small" href={chatHref(server.id)}>+ New chat</a>
        {!list ? <p className="muted">Loading…</p> : !list.chats.length ? <p className="muted">No chats yet.</p> : (
          <ul>
            {list.chats.map(c => (
              <li key={c.id} className={c.id === chat ? 'current' : ''}>
                <a href={chatHref(server.id, c.id)}><span>{c.title}</span><small className="muted">{ago(c.updated)}</small></a>
                <button className="ghost small" onClick={() => remove(c)} aria-label={`Delete the chat ${c.title}`}>×</button>
              </li>
            ))}
          </ul>
        )}
      </aside>
      <section className="card chat-main">
        <Conversation items={items} running={running} reviewing={running && reviewing} server={server.id} empty={!chat} />
        {view?.error && !running && <p className="warn">{view.error}</p>}
        {error && <p className="error">{error}</p>}
        {blocked === 'key' && <p className="warn">Chatting here uses your own API key for Anthropic or OpenRouter.{' '}
          <a href={tokensHref}>Add one under Access tokens</a>, then come back.</p>}
        {blocked === 'chat-key' && view && <p className="warn">This chat uses {providerName(view.provider)}, and you have no{' '}
          {providerName(view.provider)} key. <a href={tokensHref}>Add it under Access tokens</a>, or start a new chat.</p>}
        {blocked === 'chat-credits' && <p className="warn">This chat ran on credits, which this panel no longer sells. Start a new chat.</p>}
        {blocked === 'no-credits' && <p className="warn">You are out of credits. <a href={billingHref}>Top up on the Billing page</a>.</p>}
        {blocked === 'offline' && <p className="warn">This server is offline, so the AI cannot build on it right now.</p>}
        <Composer disabled={!!blocked || sending || !chosen} running={running} photos={chosen?.images ?? false} fresh={!chat} onSend={send} onStop={stop} />
        <div className="chat-foot muted">
          {pick && providers.length > 0 && (
            <ModelPicker providers={providers} pick={pick} catalog={catalog} balance={balance} locked={!!view} disabled={running} onPick={setPick} />
          )}
          <span className="spacer" />
          {view?.provider === 'credits' ? (view.cost ?? 0) + (cost ?? 0) > 0 && (
            <span title="What this chat has cost in credits">{usd((view.cost ?? 0) + (cost ?? 0))} in credits</span>
          ) : total && total.input + total.output > 0 && (
            <span title={`Tokens this chat has sent to and received from ${view ? providerName(view.provider) : 'the provider'}, billed to your key`}>
              {num(total.input)} tokens in · {num(total.output)} out</span>
          )}
        </div>
      </section>
    </div>
  );
}

/** "1M" or "200k". */
const tokens = (n: number) => (n >= 1_000_000 ? `${+(n / 1_000_000).toFixed(1)}M` : `${Math.round(n / 1000)}k`);

/**
 * The source (for a new chat, among those the user can pay with) and its model: a list for Anthropic's few, a
 * search over the catalog for OpenRouter's hundreds. On credits it also shows the balance.
 */
function ModelPicker({ providers, pick, catalog, balance, locked, disabled, onPick }: {
  providers: ChatSource[]; pick: Pick; catalog: Catalog | null; balance: number | null; locked: boolean; disabled: boolean; onPick: (p: Pick) => void;
}) {
  const models = catalog?.models[pick.provider] ?? [];
  const chosen = models.find(m => m.id === pick.model);
  const listId = `chat-models-${pick.provider}`;
  return (
    <div className="model-picker">
      {!locked && providers.length > 1 ? (
        <select value={pick.provider} disabled={disabled} aria-label="Provider"
          onChange={ev => { const provider = ev.target.value as ChatSource; onPick({ provider, model: DEFAULT_MODEL[provider] }); }}>
          {providers.map(p => <option key={p} value={p}>{providerName(p)}</option>)}
        </select>
      ) : <span>{providerName(pick.provider)}</span>}
      {pick.provider === 'credits' && balance !== null && (
        <span className="chat-balance">Balance {usd(balance)} <a href={billingHref}>Top up</a></span>
      )}
      {models.length <= 12 ? (
        <select value={chosen ? pick.model : ''} disabled={disabled || !catalog} aria-label="Model"
          onChange={ev => onPick({ ...pick, model: ev.target.value })}>
          {!chosen && <option value="">{catalog ? 'Pick a model' : 'Loading models…'}</option>}
          {models.map(m => <option key={m.id} value={m.id}>{m.name}</option>)}
        </select>
      ) : (
        <>
          <input type="search" list={listId} value={pick.model} disabled={disabled} spellCheck={false}
            placeholder="Search models, e.g. claude, gpt, gemini" aria-label="Model"
            onChange={ev => onPick({ ...pick, model: ev.target.value.trim() })} />
          <datalist id={listId}>
            {models.map(m => <option key={m.id} value={m.id} label={`${m.name} · ${priceText(m)}`} />)}
          </datalist>
        </>
      )}
      <span className="model-facts">
        {chosen ? <>
          {priceText(chosen)}{chosen.context ? ` · ${tokens(chosen.context)} context` : ''}
          {chosen.long && ` · prompts over ${num(chosen.long.over)} tokens cost ${chosen.long.times} times as much`}
          {!chosen.images && ' · cannot see renders'}
          {!chosen.claude && ' · the build advice was tuned on Claude models, so results may vary'}
        </> : catalog && pick.model ? `No model that can use tools is called "${pick.model}". Pick one from the list.` : null}
        {catalog?.stale.includes(pick.provider) && ` ${providerName(pick.provider)}\u2019s model list could not be read just now.`}
      </span>
    </div>
  );
}

function Conversation({ items, running, reviewing, server, empty }: { items: ChatItem[]; running: boolean; reviewing: boolean; server: string; empty: boolean }) {
  const box = useRef<HTMLDivElement>(null);
  /** Whether the reader is at the bottom; new text only scrolls the view then. */
  const pinned = useRef(true);
  useLayoutEffect(() => {
    const el = box.current!;
    if (pinned.current) el.scrollTop = el.scrollHeight;
  }, [items, running]);

  const last = items[items.length - 1];
  const waiting = running && !(last?.kind === 'tool' && !last.result);
  return (
    <div className="chat-log" ref={box} aria-live="polite"
      onScroll={ev => { const el = ev.currentTarget; pinned.current = el.scrollHeight - el.scrollTop - el.clientHeight < 40; }}>
      {empty && !items.length && (
        <div className="chat-empty muted">
          <b>Ask the AI to build something on this server.</b>
          <span>Say what and where: stand there in game, name an area you marked on the map, or give coordinates.</span>
        </div>
      )}
      {items.map((item, i) => (
        item.kind === 'tool' ? <ToolCard key={item.id} item={item} server={server} />
          : item.kind === 'review' ? <div key={i} className="chat-review"><b>Review of the build</b><div>{item.text}</div></div>
          : (
            <div key={i} className={`chat-msg ${item.kind}`}>
              {item.kind === 'user' && item.images && <div className="chat-photos">{item.images.map((src, n) => <img key={n} src={src} alt={`Picture ${n + 1} you sent`} />)}</div>}
              {item.text}
            </div>
          )
      ))}
      {waiting && <div className="chat-working muted"><span className="spinner" /> {reviewing ? 'Looking over the finished build…' : 'The AI is working…'}</div>}
    </div>
  );
}

/** A short line saying what a call does, from its input. */
function brief(input: unknown): string {
  if (!input || typeof input !== 'object') return '';
  const i = input as Record<string, unknown>;
  if (Array.isArray(i.ops)) return `${i.ops.length} op${i.ops.length === 1 ? '' : 's'}`;
  const text = JSON.stringify(i.region ?? i);
  return text === '{}' ? '' : text.length > 60 ? text.slice(0, 60) + '…' : text;
}

function ToolCard({ item, server }: { item: Extract<ChatItem, { kind: 'tool' }>; server: string }) {
  const r = item.result;
  let draft: string | null = null;
  if (r && !r.error && r.text.includes('"draft"')) {
    try {
      const d = JSON.parse(r.text).draft;
      if (typeof d === 'string') draft = d;
    } catch {
      // cut-off or not JSON: no link
    }
  }
  return (
    <div className={`chat-tool ${r?.error ? 'failed' : ''}`}>
      <details>
        <summary>
          <code>{item.name}</code> <span className="muted">{brief(item.input)}</span>
          <span className="spacer" />
          {!r ? <span className="spinner" aria-label="running" /> : r.error ? <span className="badge failed">failed</span>
            : draft ? <span className="badge running">in draft</span> : <span className="badge">done</span>}
        </summary>
        <pre>{JSON.stringify(item.input, null, 1)}</pre>
        {r && <pre>{r.text}</pre>}
      </details>
      {r?.error && <div className="error">{r.text.length > 300 ? r.text.slice(0, 300) + '…' : r.text}</div>}
      {r?.image && <img src={r.image} alt={`Render from ${item.name}`} />}
      {draft && <a href={draftHref(server, draft)}>Review the draft</a>}
    </div>
  );
}

interface Picture { name: string; type: string; url: string }

/** A picture made small enough to send: at most 1024 pixels a side, which is all a model needs of it. */
async function shrink(file: File): Promise<Picture> {
  const image = await createImageBitmap(file);
  const scale = Math.min(1, 1024 / Math.max(image.width, image.height));
  const canvas = document.createElement('canvas');
  canvas.width = Math.max(1, Math.round(image.width * scale));
  canvas.height = Math.max(1, Math.round(image.height * scale));
  const g = canvas.getContext('2d')!;
  g.fillStyle = '#fff'; // JPEG has no transparency
  g.fillRect(0, 0, canvas.width, canvas.height);
  g.drawImage(image, 0, 0, canvas.width, canvas.height);
  image.close();
  return { name: file.name, type: 'image/jpeg', url: canvas.toDataURL('image/jpeg', 0.85) };
}

const NO_WISHES = { style: '', size: '', detail: '' };
const REVIEW_KEY = 'aib.chat.review';

function Composer({ disabled, running, photos, fresh, onSend, onStop }: {
  disabled: boolean; running: boolean;
  /** The chosen model can look at pictures. */
  photos: boolean;
  /** A new chat: the pickers are for describing a build, which a reply seldom is. */
  fresh: boolean;
  onSend: (text: string, images: Picture[], review: boolean) => Promise<boolean>; onStop: () => void;
}) {
  const [text, setText] = useState('');
  const [images, setImages] = useState<Picture[]>([]);
  const [wishes, setWishes] = useState(NO_WISHES);
  const [review, setReview] = useState(true);
  const [error, setError] = useState('');
  const file = useRef<HTMLInputElement>(null);
  useEffect(() => {
    try {
      setReview(localStorage.getItem(REVIEW_KEY) !== 'off');
    } catch {
      // no storage: on, as for a first visit
    }
  }, []);

  const attach = async (files: Iterable<File>) => {
    setError('');
    const added: Picture[] = [];
    for (const f of files) {
      if (!f.type.startsWith('image/')) continue;
      try {
        added.push(await shrink(f));
      } catch {
        setError(`${f.name || 'That picture'} could not be read. Use a JPEG, PNG or WebP.`);
      }
    }
    if (images.length + added.length > MAX_IMAGES) setError(`A message can have ${MAX_IMAGES} pictures.`);
    setImages(now => [...now, ...added].slice(0, MAX_IMAGES));
  };
  const submit = async (ev?: FormEvent) => {
    ev?.preventDefault();
    if (disabled || running || !text.trim() || (images.length > 0 && !photos)) return;
    if (await onSend(withWishes(text, wishes), images, review)) {
      setText('');
      setImages([]);
      setWishes(NO_WISHES);
    }
  };
  const onKey = (ev: KeyboardEvent<HTMLTextAreaElement>) => {
    if (ev.key === 'Enter' && !ev.shiftKey && !ev.nativeEvent.isComposing) submit(ev);
  };
  const picker = (label: string, key: keyof typeof NO_WISHES, options: readonly string[]) => (
    <label>{label}
      <select value={wishes[key]} disabled={disabled} onChange={ev => setWishes({ ...wishes, [key]: ev.target.value })}>
        <option value="">AI decides</option>
        {options.map(o => <option key={o} value={o}>{o[0].toUpperCase() + o.slice(1)}</option>)}
      </select>
    </label>
  );
  return (
    <form className="chat-compose" onSubmit={submit}>
      {images.length > 0 && (
        <div className="chat-photos">
          {images.map((p, i) => (
            <span key={i}><img src={p.url} alt={p.name} />
              <button type="button" className="ghost small" aria-label={`Remove ${p.name || 'the picture'}`} onClick={() => setImages(images.filter((_, n) => n !== i))}>×</button></span>
          ))}
        </div>
      )}
      {images.length > 0 && !photos && <p className="warn">This model cannot see pictures. Pick another model or remove them.</p>}
      {error && <p className="error">{error}</p>}
      <div className="chat-composer">
        <textarea value={text} onChange={ev => setText(ev.target.value)} onKeyDown={onKey} rows={2} maxLength={7900}
          onPaste={ev => { if (photos && ev.clipboardData.files.length) { ev.preventDefault(); attach(ev.clipboardData.files); } }}
          placeholder={fresh ? 'A cosy house by the river at @river…' : 'Make the roof steeper, add a balcony…'} aria-label="Message to the AI" disabled={disabled} />
        {running ? <button type="button" className="ghost" onClick={onStop}>Stop</button>
          : <button type="submit" disabled={disabled || !text.trim() || (images.length > 0 && !photos)}>Send</button>}
      </div>
      <div className="chat-options muted">
        {photos && (
          <>
            <button type="button" className="ghost small" disabled={disabled || images.length >= MAX_IMAGES} onClick={() => file.current!.click()}>Add picture</button>
            <input ref={file} type="file" accept="image/jpeg,image/png,image/webp" multiple hidden
              onChange={ev => { attach([...ev.target.files ?? []]); ev.target.value = ''; }} />
          </>
        )}
        {fresh && <>{picker('Style', 'style', STYLES)}{picker('Size', 'size', SIZES)}{picker('Detail', 'detail', DETAILS)}</>}
        <label title="After a build the AI looks at it again from three sides and fixes what is weak. This uses more tokens.">
          <input type="checkbox" checked={review} onChange={ev => {
            setReview(ev.target.checked);
            try {
              localStorage.setItem(REVIEW_KEY, ev.target.checked ? 'on' : 'off');
            } catch {
              // no storage: holds until the page closes
            }
          }} /> Review and improve the build
        </label>
      </div>
    </form>
  );
}
