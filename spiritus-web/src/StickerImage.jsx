import { useEffect, useState } from 'react';
import { api } from './lib/api.js';

// #631: «голый» стикер вместо файлового чипа — Blob с Bearer (вложение-снапшот
// kind=STICKER отдаётся через /api/attachments/{id}/content, либо через пак по stickerPackId).
const CACHE_LIMIT = 100;
const cache = new Map(); // key -> Promise<objectURL|null>

function loadSticker(message, attachment) {
  const packId = attachment?.stickerPackId || message?.stickerPackId;
  const stickerId = attachment?.stickerId || message?.stickerId;
  const key = attachment?.id
    ? `att:${attachment.id}`
    : packId && stickerId
      ? `pack:${packId}:${stickerId}`
      : null;
  if (!key) return Promise.resolve(null);
  if (cache.has(key)) {
    const hit = cache.get(key);
    cache.delete(key);
    cache.set(key, hit); // LRU: недавно использованные не вытесняем
    return hit;
  }
  const promise = (attachment?.id
    ? api.downloadAttachmentBlob(attachment.id)
    : api.downloadStickerBlob(packId, stickerId)
  )
    .then((blob) => URL.createObjectURL(blob))
    .catch(() => {
      cache.delete(key); // не кэшируем ошибку навсегда
      return null;
    });
  cache.set(key, promise);
  if (cache.size > CACHE_LIMIT) {
    // objectURL не отзываем при вытеснении: картинка может быть ещё видна в ленте.
    cache.delete(cache.keys().next().value);
  }
  return promise;
}

export default function StickerImage({ message, attachment }) {
  const [src, setSrc] = useState(null);
  const [failed, setFailed] = useState(false);
  const key = attachment?.id || `${message?.stickerPackId || ''}:${message?.stickerId || ''}`;

  useEffect(() => {
    let alive = true;
    setSrc(null);
    setFailed(false);
    loadSticker(message, attachment).then((url) => {
      if (!alive) return;
      if (url) setSrc(url);
      else setFailed(true);
    });
    return () => { alive = false; };
  }, [key]);

  if (failed) return <span className="sticker-fallback">Стикер</span>;
  return (
    <span className="sticker-view">
      {src ? <img className="sticker-image" src={src} alt="Стикер" draggable={false} /> : <span className="sticker-loading" aria-label="Стикер" />}
    </span>
  );
}
