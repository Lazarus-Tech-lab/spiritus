import { useEffect, useMemo, useState } from 'react';
import { api } from './lib/api.js';
import { StickerImg, usePacks } from './EmojiPanel.jsx';
import { GIF_PACK_TITLE, isStale, stickerQuery, suggestStickers } from './lib/stickerLogic.js';

// #527: оверлей подсказок стикеров над полем ввода по одному слову/эмодзи (с задержкой, как emoji-suggest #510).
// Порядок: недавние → избранные → установленные → публичные (публичные — только если не включено «только мои»).

const DELAY_MS = 350;
const PUBLIC_PACKS_MAX = 12;
let publicCache = { at: 0, data: [], promise: null };

async function loadPublicPacks() {
  if (publicCache.promise) return publicCache.promise;
  if (publicCache.data.length && !isStale(publicCache.at)) return publicCache.data;
  publicCache.promise = (async () => {
    const list = (await api.listStickerPacks({ kind: 'STICKER' })).slice(0, PUBLIC_PACKS_MAX);
    const details = await Promise.all(list.map((p) => api.stickerPackDetail(p.id).catch(() => null)));
    return list.map((p, i) => ({ pack: p, stickers: details[i]?.stickers || [] }));
  })().then((data) => { publicCache = { at: Date.now(), data, promise: null }; return data; })
    .catch(() => { publicCache.promise = null; return []; });
  return publicCache.promise;
}

export default function StickerSuggest({ draft, prefs, recents, favorites, disabled, onPick }) {
  const enabled = prefs.stickerSuggest && !!stickerQuery(draft);
  const [query, setQuery] = useState(null);
  const [pub, setPub] = useState([]);
  const { packs } = usePacks('STICKER', prefs.stickerSuggest);

  // Задержка: подсказка появляется, когда ввод «остановился».
  useEffect(() => {
    if (!enabled) { setQuery(null); return undefined; }
    const t = setTimeout(() => setQuery(stickerQuery(draft)), DELAY_MS);
    return () => clearTimeout(t);
  }, [draft, enabled]);

  useEffect(() => {
    if (!query || prefs.onlyMine) return;
    let alive = true;
    loadPublicPacks().then((d) => alive && setPub(d));
    return () => { alive = false; };
  }, [query, prefs.onlyMine]);

  const items = useMemo(() => (query ? suggestStickers(query, {
    recents,
    favorites,
    packs: packs.filter((p) => p.pack.title !== GIF_PACK_TITLE),
    publicPacks: pub,
    onlyMine: prefs.onlyMine,
  }) : []), [query, recents, favorites, packs, pub, prefs.onlyMine]);

  if (!enabled || !items.length) return null;
  return (
    <div className="sticker-suggest" role="listbox" aria-label="Подсказки стикеров">
      {items.map((it) => (
        <button type="button" key={`${it.packId}:${it.sticker.id}`} className="sticker-cell" disabled={disabled}
          title={it.sticker.name || ''} onClick={() => onPick(it.packId, it.sticker)}>
          <StickerImg packId={it.packId} sticker={it.sticker} />
        </button>
      ))}
    </div>
  );
}
