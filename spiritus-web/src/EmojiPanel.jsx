import { useEffect, useMemo, useRef, useState } from 'react';
import { api } from './lib/api.js';
import { CustomEmoji } from './CustomEmoji.jsx';
import { GROUPS, TONES, loadDict, search, withTone } from './lib/emojiSearch.js';
import { customEmojiToken } from './lib/emojiSuggest.js';
import { createPacksStore } from './lib/packsStore.js';
import { GIF_PACK_TITLE, findGifPack, matchCustoms, pairOf } from './lib/stickerLogic.js';

// #463/#527: панель «Эмодзи | GIF | Стикеры» (паритет с Android MessagePanel).
// Словарь грузится лениво из /emoji_dict.tsv; свои смайлики и стикеры — из паков пользователя (общий кэш packsStore).

export const packsStore = createPacksStore(api);

/** Паки kind из общего кэша; при монтировании перечитывает, если кэш старше N минут (или сброшен). */
export function usePacks(kind, enabled = true) {
  const [packs, setPacks] = useState(() => packsStore.peek(kind) || []);
  const [error, setError] = useState(null);
  const [loaded, setLoaded] = useState(!!packsStore.peek(kind));
  useEffect(() => {
    if (!enabled) return undefined;
    let alive = true;
    const off = packsStore.subscribe((k, data) => { if (alive && k === kind) { setPacks(data); setLoaded(true); } });
    packsStore.load(kind).then((d) => { if (alive) { setPacks(d); setLoaded(true); setError(null); } })
      .catch(() => alive && setError('Не удалось загрузить паки'));
    return () => { alive = false; off(); };
  }, [kind, enabled]);
  return { packs, loaded, error };
}

/** Словарь и свои смайлики; загружаются, когда enabled становится true. */
export function useEmojiData(enabled) {
  const [dict, setDict] = useState(null);
  useEffect(() => {
    if (!enabled) return;
    let alive = true;
    loadDict().then((d) => alive && setDict(d)).catch(() => {});
    return () => { alive = false; };
  }, [enabled]);
  const { packs: emojiPacks } = usePacks('EMOJI', enabled);
  const customs = useMemo(() => emojiPacks.flatMap(({ pack, stickers }) => stickers.map((s) => ({
    packId: pack.id, stickerId: s.id, name: s.name || '', emojis: s.emojis?.length ? s.emojis : (s.emoji ? [s.emoji] : []),
    keywords: s.keywords || [], rev: s.rev || 0,
  }))), [emojiPacks]);
  return { dict, emojiPacks, customs };
}

const stickerUrls = new Map();
export function StickerImg({ packId, sticker }) {
  const [src, setSrc] = useState(null);
  useEffect(() => {
    let alive = true;
    const key = `${sticker.id}:${sticker.rev || 0}`;
    if (!stickerUrls.has(key)) {
      stickerUrls.set(key, api.downloadStickerBlob(packId, sticker.id, sticker.rev)
        .then((b) => URL.createObjectURL(b)).catch(() => null));
    }
    stickerUrls.get(key).then((u) => alive && setSrc(u));
    return () => { alive = false; };
  }, [packId, sticker.id, sticker.rev]);
  return src ? <img src={src} alt={sticker.emoji || sticker.name || ''} /> : <span className="sticker-ph">{sticker.emoji || '…'}</span>;
}

/** Иконка пака для быстрой навигации: первый стикер или буква названия. */
function PackIcon({ pack, stickers }) {
  return stickers[0] ? <StickerImg packId={pack.id} sticker={stickers[0]} /> : <span>{(pack.title || '?').slice(0, 1)}</span>;
}

function PackNav({ packs, onJump }) {
  const shown = packs.filter((p) => p.stickers.length);
  if (shown.length < 2) return null;
  return (
    <div className="pack-nav" role="tablist" aria-label="Паки">
      {shown.map(({ pack, stickers }) => (
        <button type="button" key={pack.id} className="pack-nav-btn" title={pack.title} onClick={() => onJump(pack.id)}>
          <PackIcon pack={pack} stickers={stickers} />
        </button>
      ))}
    </div>
  );
}

function GifTab({ selfId, disabled, onSendSticker }) {
  const { packs, loaded, error } = usePacks('STICKER');
  const [busy, setBusy] = useState(false);
  const [err, setErr] = useState(null);
  const fileRef = useRef(null);
  const gifEntry = useMemo(() => {
    const p = findGifPack(packs.map((x) => x.pack), selfId);
    return p ? packs.find((x) => x.pack.id === p.id) : null;
  }, [packs, selfId]);
  const gifs = useMemo(() => (gifEntry ? [...gifEntry.stickers].sort((a, b) => (b.sortOrder || 0) - (a.sortOrder || 0)) : []), [gifEntry]);

  const onFile = async (e) => {
    const file = e.target.files?.[0];
    e.target.value = '';
    if (!file) return;
    if (file.type !== 'image/gif') { setErr('Нужен файл GIF'); return; }
    setBusy(true);
    setErr(null);
    try {
      const pack = gifEntry?.pack || await api.createStickerPack({ title: GIF_PACK_TITLE, isPublic: false });
      await api.addSticker(pack.id, file);
      packsStore.invalidate();
      await packsStore.load('STICKER', { force: true });
    } catch (ex) {
      setErr(ex?.message || 'Не удалось добавить GIF');
    } finally {
      setBusy(false);
    }
  };
  const remove = async (s) => {
    if (!gifEntry || !window.confirm('Удалить GIF из сохранённых?')) return;
    try {
      await api.deleteSticker(gifEntry.pack.id, s.id);
      await packsStore.load('STICKER', { force: true });
    } catch (ex) { setErr(ex?.message || 'Не удалось удалить'); }
  };

  return (
    <>
      <input ref={fileRef} type="file" accept="image/gif" hidden onChange={onFile} />
      <button type="button" className="secondary-button" disabled={busy} onClick={() => fileRef.current?.click()}>
        {busy ? 'Загружаем…' : '+ Добавить GIF'}
      </button>
      {(err || error) && <p className="alert alert-error">{err || error}</p>}
      {!loaded && !error && <p className="muted center">Загружаем…</p>}
      {loaded && !gifs.length && <p className="muted center">Нет сохранённых GIF</p>}
      <div className="sticker-grid">
        {gifs.map((s) => (
          <button type="button" key={s.id} className="sticker-cell" disabled={disabled} title="Отправить (ПКМ — удалить)"
            onClick={() => onSendSticker(gifEntry.pack.id, s)}
            onContextMenu={(e) => { e.preventDefault(); remove(s); }}>
            <StickerImg packId={gifEntry.pack.id} sticker={s} />
          </button>
        ))}
      </div>
    </>
  );
}

/**
 * onInsert(text, emoji?) — вставка в позицию курсора; onSendSticker(packId, sticker) — отправка стикера;
 * prefs/onPref — настройки (подсказки, автозамена, оттенок, стикеры); recents — недавние стандартные эмодзи;
 * onClose — закрыть панель (Esc в поиске); selfId — id пользователя (личный пак GIF).
 */
export default function EmojiPanel({ data, recents, prefs, onPref, onInsert, onSendSticker, onClose, selfId, disabled }) {
  const [tab, setTab] = useState('emoji');
  const [query, setQuery] = useState('');
  const [showSettings, setShowSettings] = useState(false);
  const bodyRef = useRef(null);
  const { dict, emojiPacks } = data;
  usePacks('EMOJI'); // при открытии панели перечитать паки, если кэш старше 5 минут
  const { packs: stickerPacksAll, loaded: stickersLoaded, error: stickerError } = usePacks('STICKER', tab === 'stickers');
  const stickerPacks = useMemo(() => stickerPacksAll.filter((p) => p.pack.title !== GIF_PACK_TITLE), [stickerPacksAll]);

  const q = query.trim();
  const byGroup = useMemo(() => {
    if (!dict) return [];
    const g = GROUPS.map(() => []);
    dict.forEach((e) => (g[e.group] || g[0]).push(e));
    return g;
  }, [dict]);
  const results = useMemo(() => (dict && q ? search(dict, q) : []), [dict, q]);
  const customResults = useMemo(() => matchCustoms(emojiPacks, q), [emojiPacks, q]); // ё=е

  const jump = (id) => bodyRef.current?.querySelector(`[data-pack="${id}"]`)?.scrollIntoView({ block: 'start', behavior: 'smooth' });
  const onSearchKey = (e) => { if (e.key === 'Escape') { e.preventDefault(); e.stopPropagation(); onClose?.(); } };

  const stdButton = (e) => {
    const ch = withTone(e, prefs.tone);
    return <button type="button" key={e.emoji} className="emoji-cell" onClick={() => onInsert(ch, ch)}>{ch}</button>;
  };
  const customButton = (packId, s) => (
    <button type="button" key={s.id} className="emoji-cell" title={s.name || ''} onClick={() => onInsert(customEmojiToken(s, packId))}>
      <CustomEmoji emoji={(s.emojis && s.emojis[0]) || s.emoji || '🙂'} packId={packId} stickerId={s.id} rev={s.rev} />
    </button>
  );
  const tabBtn = (id, label) => (
    <button type="button" className={`emoji-tab${tab === id ? ' active' : ''}`} onClick={() => { setTab(id); setQuery(''); }}>{label}</button>
  );

  return (
    <div className="emoji-panel" role="dialog" aria-label="Эмодзи, GIF и стикеры">
      <div className="emoji-panel-head">
        {tabBtn('emoji', 'Эмодзи')}
        {tabBtn('gif', 'GIF')}
        {tabBtn('stickers', 'Стикеры')}
        {tab === 'emoji' && (
          <input className="emoji-search" type="search" value={query} placeholder="Поиск эмодзи" onKeyDown={onSearchKey} onChange={(e) => setQuery(e.target.value)} />
        )}
        <button type="button" className="icon-button" onClick={() => setShowSettings((v) => !v)} aria-label="Настройки эмодзи" title="Настройки эмодзи">⚙</button>
      </div>

      {showSettings && (
        <div className="emoji-settings">
          <label><input type="checkbox" checked={prefs.suggest} onChange={(e) => onPref('suggest', e.target.checked)} /> Подсказки эмодзи</label>
          <label><input type="checkbox" checked={prefs.autoReplace} onChange={(e) => onPref('autoReplace', e.target.checked)} /> Автозамена эмодзи</label>
          <label><input type="checkbox" checked={prefs.stickerSuggest} onChange={(e) => onPref('stickerSuggest', e.target.checked)} /> Подсказки стикеров</label>
          <label><input type="checkbox" checked={prefs.onlyMine} onChange={(e) => onPref('onlyMine', e.target.checked)} /> Только мои паки</label>
          <span className="emoji-tones">
            Оттенок кожи:
            {['', ...TONES].map((t) => (
              <button type="button" key={t || 'none'} className={`emoji-cell${prefs.tone === t ? ' active' : ''}`} onClick={() => onPref('tone', t)} aria-label={t ? `Оттенок ${t}` : 'Без оттенка'}>{t || '✋'}</button>
            ))}
          </span>
        </div>
      )}

      {tab === 'emoji' && <PackNav packs={emojiPacks} onJump={jump} />}
      {tab === 'stickers' && <PackNav packs={stickerPacks} onJump={jump} />}

      <div className="emoji-panel-body" ref={bodyRef}>
        {tab === 'emoji' && !dict && <p className="muted center">Загружаем…</p>}
        {tab === 'emoji' && dict && q && (
          <div className="emoji-grid">
            {customResults.map(({ pack, s }) => customButton(pack.id, s))}
            {results.map(stdButton)}
            {!results.length && !customResults.length && <p className="muted center">Ничего не найдено</p>}
          </div>
        )}
        {tab === 'emoji' && dict && !q && (
          <>
            {!!recents.length && (
              <section>
                <h4>Недавние</h4>
                <div className="emoji-grid">
                  {recents.map((r) => <button type="button" key={r} className="emoji-cell" onClick={() => onInsert(r, r)}>{r}</button>)}
                </div>
              </section>
            )}
            {byGroup.map((list, i) => !!list.length && (
              <section key={GROUPS[i]}>
                <h4>{GROUPS[i]}</h4>
                <div className="emoji-grid">{list.map(stdButton)}</div>
              </section>
            ))}
            {emojiPacks.map(({ pack, stickers }) => !!stickers.length && (
              <section key={pack.id} data-pack={pack.id}>
                <h4>{pack.title}</h4>
                <div className="emoji-grid">{stickers.map((s) => customButton(pack.id, s))}</div>
              </section>
            ))}
          </>
        )}
        {tab === 'gif' && <GifTab selfId={selfId} disabled={disabled} onSendSticker={onSendSticker} />}
        {tab === 'stickers' && (
          <>
            {stickerError && <p className="alert alert-error">{stickerError}</p>}
            {!stickersLoaded && !stickerError && <p className="muted center">Загружаем…</p>}
            {stickersLoaded && !stickerPacks.some((p) => p.stickers.length) && (
              <p className="muted center">Нет стикеров. Добавьте паки в приложении.</p>
            )}
            {stickerPacks.map(({ pack, stickers }) => !!stickers.length && (
              <section key={pack.id} data-pack={pack.id}>
                <h4>{pack.title}</h4>
                <div className="sticker-grid">
                  {stickers.map((s) => (
                    <button type="button" key={s.id} className="sticker-cell" disabled={disabled} title={s.name || ''} onClick={() => onSendSticker(pack.id, s, pairOf(pack.id, s.id))}>
                      <StickerImg packId={pack.id} sticker={s} />
                    </button>
                  ))}
                </div>
              </section>
            ))}
          </>
        )}
      </div>
    </div>
  );
}
