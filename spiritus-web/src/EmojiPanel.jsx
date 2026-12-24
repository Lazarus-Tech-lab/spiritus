import { useEffect, useMemo, useState } from 'react';
import { api } from './lib/api.js';
import { CustomEmoji } from './CustomEmoji.jsx';
import { GROUPS, TONES, loadDict, search, withTone } from './lib/emojiSearch.js';
import { customEmojiToken } from './lib/emojiSuggest.js';

// #463: панель «Эмодзи | Стикеры» (паритет с Android MessagePanel, этап 1).
// Словарь грузится лениво из /emoji_dict.tsv; свои смайлики и стикеры — из паков пользователя.

const packsCache = { EMOJI: null, STICKER: null };

async function loadPacksWithStickers(kind, force = false) {
  if (packsCache[kind] && !force) return packsCache[kind];
  const packs = await api.listMyStickerPacks(kind); // порядок — как отдал сервер
  const details = await Promise.all(packs.map((p) => api.stickerPackDetail(p.id).catch(() => null)));
  const out = packs.map((p, i) => ({ pack: p, stickers: details[i]?.stickers || [] }));
  packsCache[kind] = out;
  return out;
}

/** Словарь и свои смайлики; загружаются один раз, когда enabled становится true. */
export function useEmojiData(enabled) {
  const [dict, setDict] = useState(null);
  const [emojiPacks, setEmojiPacks] = useState([]);
  useEffect(() => {
    if (!enabled) return undefined;
    let alive = true;
    loadDict().then((d) => alive && setDict(d)).catch(() => {});
    loadPacksWithStickers('EMOJI').then((p) => alive && setEmojiPacks(p)).catch(() => {});
    return () => { alive = false; };
  }, [enabled]);
  const customs = useMemo(() => emojiPacks.flatMap(({ pack, stickers }) => stickers.map((s) => ({
    packId: pack.id, stickerId: s.id, name: s.name || '', emojis: s.emojis?.length ? s.emojis : (s.emoji ? [s.emoji] : []),
    keywords: s.keywords || [], rev: s.rev || 0,
  }))), [emojiPacks]);
  return { dict, emojiPacks, customs };
}

const stickerUrls = new Map();
function StickerImg({ packId, sticker }) {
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

/**
 * onInsert(text, emoji?) — вставка в позицию курсора; onSendSticker(packId, sticker) — отправка стикера;
 * prefs/onPref — настройки (подсказки, автозамена, оттенок); recents — недавние стандартные эмодзи.
 */
export default function EmojiPanel({ data, recents, prefs, onPref, onInsert, onSendSticker, disabled }) {
  const [tab, setTab] = useState('emoji');
  const [query, setQuery] = useState('');
  const [showSettings, setShowSettings] = useState(false);
  const [stickerPacks, setStickerPacks] = useState(null);
  const [stickerError, setStickerError] = useState(null);
  const { dict, emojiPacks } = data;

  useEffect(() => {
    if (tab !== 'stickers' || stickerPacks) return;
    loadPacksWithStickers('STICKER').then(setStickerPacks).catch(() => setStickerError('Не удалось загрузить стикеры'));
  }, [tab, stickerPacks]);

  const q = query.trim();
  const byGroup = useMemo(() => {
    if (!dict) return [];
    const g = GROUPS.map(() => []);
    dict.forEach((e) => (g[e.group] || g[0]).push(e));
    return g;
  }, [dict]);
  const results = useMemo(() => (dict && q ? search(dict, q) : []), [dict, q]);
  const customResults = useMemo(() => {
    if (!q) return [];
    const n = q.toLowerCase();
    return emojiPacks.flatMap(({ pack, stickers }) => stickers
      .filter((s) => (s.name || '').toLowerCase().includes(n) || (s.keywords || []).some((k) => k.toLowerCase().startsWith(n)))
      .map((s) => ({ pack, s })));
  }, [emojiPacks, q]);

  const stdButton = (e) => {
    const ch = withTone(e, prefs.tone);
    return <button type="button" key={e.emoji} className="emoji-cell" onClick={() => onInsert(ch, ch)}>{ch}</button>;
  };
  const customButton = (packId, s) => (
    <button type="button" key={s.id} className="emoji-cell" title={s.name || ''} onClick={() => onInsert(customEmojiToken(s, packId))}>
      <CustomEmoji emoji={(s.emojis && s.emojis[0]) || s.emoji || '🙂'} packId={packId} stickerId={s.id} rev={s.rev} />
    </button>
  );

  return (
    <div className="emoji-panel" role="dialog" aria-label="Эмодзи и стикеры">
      <div className="emoji-panel-head">
        <button type="button" className={`emoji-tab${tab === 'emoji' ? ' active' : ''}`} onClick={() => setTab('emoji')}>Эмодзи</button>
        <button type="button" className={`emoji-tab${tab === 'stickers' ? ' active' : ''}`} onClick={() => setTab('stickers')}>Стикеры</button>
        {tab === 'emoji' && (
          <input className="emoji-search" type="search" value={query} placeholder="Поиск эмодзи" onChange={(e) => setQuery(e.target.value)} />
        )}
        <button type="button" className="icon-button" onClick={() => setShowSettings((v) => !v)} aria-label="Настройки эмодзи" title="Настройки эмодзи">⚙</button>
      </div>

      {showSettings && (
        <div className="emoji-settings">
          <label><input type="checkbox" checked={prefs.suggest} onChange={(e) => onPref('suggest', e.target.checked)} /> Подсказки эмодзи</label>
          <label><input type="checkbox" checked={prefs.autoReplace} onChange={(e) => onPref('autoReplace', e.target.checked)} /> Автозамена эмодзи</label>
          <span className="emoji-tones">
            Оттенок кожи:
            {['', ...TONES].map((t) => (
              <button type="button" key={t || 'none'} className={`emoji-cell${prefs.tone === t ? ' active' : ''}`} onClick={() => onPref('tone', t)} aria-label={t ? `Оттенок ${t}` : 'Без оттенка'}>{t || '✋'}</button>
            ))}
          </span>
        </div>
      )}

      <div className="emoji-panel-body">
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
              <section key={pack.id}>
                <h4>{pack.title}</h4>
                <div className="emoji-grid">{stickers.map((s) => customButton(pack.id, s))}</div>
              </section>
            ))}
          </>
        )}
        {tab === 'stickers' && (
          <>
            {stickerError && <p className="alert alert-error">{stickerError}</p>}
            {!stickerPacks && !stickerError && <p className="muted center">Загружаем…</p>}
            {stickerPacks && !stickerPacks.some((p) => p.stickers.length) && (
              <p className="muted center">Нет стикеров. Добавьте паки в приложении.</p>
            )}
            {stickerPacks?.map(({ pack, stickers }) => !!stickers.length && (
              <section key={pack.id}>
                <h4>{pack.title}</h4>
                <div className="sticker-grid">
                  {stickers.map((s) => (
                    <button type="button" key={s.id} className="sticker-cell" disabled={disabled} title={s.name || ''} onClick={() => onSendSticker(pack.id, s)}>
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
