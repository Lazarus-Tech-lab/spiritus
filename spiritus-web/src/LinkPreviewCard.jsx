import { useEffect, useState } from 'react';
import { api } from './lib/api.js';

// #631: карточка OpenGraph-превью ссылки (MessageResponse.linkPreview).
// Картинка защищена Bearer — грузим blob с токеном, при ошибке/отсутствии — инициалы сайта.
export function isOpenableWebUrl(url) {
  const raw = String(url || '').trim();
  if (!/^https?:\/\//i.test(raw)) return false;
  try {
    const parsed = new URL(raw);
    return (parsed.protocol === 'http:' || parsed.protocol === 'https:') && Boolean(parsed.hostname);
  } catch {
    return false;
  }
}

export default function LinkPreviewCard({ chatId, messageId, preview }) {
  const url = isOpenableWebUrl(preview?.url) ? String(preview.url).trim() : null;
  const hasImage = Boolean(url && preview?.imageUrl);
  const [imgUrl, setImgUrl] = useState(null);
  const [failed, setFailed] = useState(false);

  useEffect(() => {
    if (!hasImage || !chatId || !messageId) {
      setImgUrl(null);
      setFailed(false);
      return undefined;
    }
    let alive = true;
    let created = null;
    setFailed(false);
    api.downloadLinkPreviewImage(chatId, messageId)
      .then((blob) => {
        if (!alive) return;
        created = URL.createObjectURL(blob);
        setImgUrl(created);
      })
      .catch(() => { if (alive) setFailed(true); });
    return () => {
      alive = false;
      if (created) URL.revokeObjectURL(created);
    };
  }, [chatId, messageId, hasImage, preview?.imageUrl]);

  if (!url) return null;
  let host = '';
  try {
    host = new URL(url).hostname.replace(/^www\./, '');
  } catch {
    host = '';
  }
  const site = String(preview.siteName || host || '').trim();
  const initial = (site || preview.title || '?').trim().charAt(0).toUpperCase();
  const showImage = hasImage && imgUrl && !failed;

  return (
    <a className="link-preview-card" href={url} target="_blank" rel="noopener noreferrer nofollow" title={url}>
      {showImage
        ? <img className="link-preview-image" src={imgUrl} alt="" />
        : <span className="link-preview-initials" aria-hidden="true">{initial}</span>}
      <span className="link-preview-text">
        {site && <span className="link-preview-site">{site}</span>}
        {preview.title && <strong className="link-preview-title">{String(preview.title).trim()}</strong>}
        {preview.description && <span className="link-preview-description">{String(preview.description).trim()}</span>}
      </span>
    </a>
  );
}
