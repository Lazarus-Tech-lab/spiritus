import { useEffect, useState } from 'react';
import { api, errorText } from './lib/api.js';

// #631: полноэкранный просмотр изображений/миниатюр; закрытие по Esc, крестику или клику по фону,
// отдельная кнопка «Скачать», перелистывание всех фото сообщения (в т.ч. скрытых за «+N»).
// Картинка всегда качается собственным Blob по id: objectURL миниатюры в ленте может быть отозван.
export default function ImageLightbox({ items, index, onIndex, onClose, onError }) {
  const [blobUrl, setBlobUrl] = useState(null);
  const [loading, setLoading] = useState(false);
  const item = items?.[index] || null;
  const many = (items?.length || 0) > 1;

  useEffect(() => {
    const onKey = (e) => {
      if (e.key === 'Escape') onClose();
      else if (e.key === 'ArrowLeft' && many) onIndex((index - 1 + items.length) % items.length);
      else if (e.key === 'ArrowRight' && many) onIndex((index + 1) % items.length);
    };
    document.addEventListener('keydown', onKey);
    const prevOverflow = document.body.style.overflow;
    document.body.style.overflow = 'hidden';
    return () => {
      document.removeEventListener('keydown', onKey);
      document.body.style.overflow = prevOverflow;
    };
  }, [index, items, many, onClose, onIndex]);

  useEffect(() => {
    if (!item) {
      setBlobUrl(null);
      setLoading(false);
      return undefined;
    }
    let alive = true;
    let created = null;
    setBlobUrl(null);
    setLoading(true);
    api.downloadAttachmentBlob(item.id)
      .then((blob) => {
        if (!alive) return;
        created = URL.createObjectURL(blob);
        setBlobUrl(created);
        setLoading(false);
      })
      .catch((err) => {
        if (!alive) return;
        setLoading(false);
        onError?.(errorText(err));
      });
    return () => {
      alive = false;
      if (created) URL.revokeObjectURL(created);
    };
  }, [item, onError]);

  if (!item) return null;

  const download = async () => {
    try {
      let href = blobUrl;
      if (!href) {
        const blob = await api.downloadAttachmentBlob(item.id);
        href = URL.createObjectURL(blob);
        setTimeout(() => URL.revokeObjectURL(href), 1000);
      }
      const a = document.createElement('a');
      a.href = href;
      a.download = item.fileName || 'image';
      document.body.appendChild(a);
      a.click();
      a.remove();
    } catch (err) {
      onError?.(errorText(err));
    }
  };

  return (
    <div className="lightbox" role="dialog" aria-modal="true" aria-label="Просмотр изображения" onClick={onClose}>
      <div className="lightbox-bar" onClick={(e) => e.stopPropagation()}>
        <span className="lightbox-count">{many ? `${index + 1} / ${items.length}` : (item.fileName || '')}</span>
        <span className="lightbox-actions">
          <button type="button" className="lightbox-button" onClick={download}>Скачать</button>
          <button type="button" className="lightbox-button lightbox-close" onClick={onClose} aria-label="Закрыть">✕</button>
        </span>
      </div>
      <div className="lightbox-stage">
        {many && (
          <button
            type="button"
            className="lightbox-nav prev"
            onClick={(e) => { e.stopPropagation(); onIndex((index - 1 + items.length) % items.length); }}
            aria-label="Предыдущее изображение"
          >
            ‹
          </button>
        )}
        {loading && !blobUrl ? <span className="lightbox-loading">Загрузка…</span> : (
          blobUrl
            ? <img className="lightbox-image" src={blobUrl} alt={item.fileName || 'Изображение'} onClick={(e) => e.stopPropagation()} />
            : <span className="lightbox-loading">Не удалось загрузить изображение</span>
        )}
        {many && (
          <button
            type="button"
            className="lightbox-nav next"
            onClick={(e) => { e.stopPropagation(); onIndex((index + 1) % items.length); }}
            aria-label="Следующее изображение"
          >
            ›
          </button>
        )}
      </div>
    </div>
  );
}
