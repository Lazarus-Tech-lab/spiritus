import { useEffect, useState } from 'react';
import { api } from './lib/api.js';

// #319: свои смайлики — токен <:😀:packId:stickerId> в тексте; картинка размером с эмодзи, до загрузки — эмодзи.
const UUID = '[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}';
export const EMOJI_TOKEN = new RegExp(`<:([^:<>\\s]{1,16}):(${UUID}):(${UUID})>`, 'g');

const cache = new Map(); // stickerId -> Promise<objectURL|null>

function load(packId, stickerId, rev) {
  const key = `${stickerId}:${rev || 0}`;
  if (!cache.has(key)) {
    cache.set(key, api.downloadStickerBlob(packId, stickerId, rev)
      .then((blob) => URL.createObjectURL(blob))
      .catch(() => null));
  }
  return cache.get(key);
}

export function CustomEmoji({ emoji, packId, stickerId, rev }) {
  const [src, setSrc] = useState(null);
  useEffect(() => {
    let alive = true;
    load(packId, stickerId, rev).then((url) => { if (alive) setSrc(url); });
    return () => { alive = false; };
  }, [packId, stickerId, rev]);
  return src ? <img className="custom-emoji" src={src} alt={emoji} title={emoji} /> : <span>{emoji}</span>;
}

/** Текст с токенами → массив строк и смайликов. */
export function withCustomEmoji(text, keyPrefix = 'ce') {
  if (typeof text !== 'string' || !text.includes('<:')) return text;
  const out = [];
  let last = 0;
  let i = 0;
  for (const m of text.matchAll(EMOJI_TOKEN)) {
    if (m.index > last) out.push(text.slice(last, m.index));
    out.push(<CustomEmoji key={`${keyPrefix}-${i++}`} emoji={m[1]} packId={m[2]} stickerId={m[3]} />);
    last = m.index + m[0].length;
  }
  if (!out.length) return text;
  if (last < text.length) out.push(text.slice(last));
  return out;
}

/** Для превью и уведомлений: токен → его эмодзи. */
export function customEmojiFallback(text) {
  return typeof text === 'string' ? text.replace(EMOJI_TOKEN, (_, e) => e) : text;
}
