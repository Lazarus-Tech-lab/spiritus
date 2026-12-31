import { useCallback, useEffect, useState } from 'react';
import { api } from './lib/api.js';
import { stepIndex, clampIndex, toggleId, buildPrivacyBody, peopleFromChats } from './lib/profilePhotos.js';

// #547: история фото профиля (#331) и приватность фото (#332) в окне «Мой профиль».

const ALLOWED = ['image/jpeg', 'image/png', 'image/webp'];
const MAX_BYTES = 10 * 1024 * 1024;

export default function ProfilePhotos({ meId, chats, chatLabel, refreshKey, onProfile, onToast }) {
  const [photos, setPhotos] = useState([]);
  const [idx, setIdx] = useState(0);
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState('');
  const [privacy, setPrivacy] = useState(null);
  const [publicUrl, setPublicUrl] = useState(null);
  const [showExc, setShowExc] = useState(false);

  const loadPhotos = useCallback(async () => {
    try {
      const list = await api.userPhotos(meId);
      setPhotos(list || []);
      setIdx(0);
    } catch (e) {
      setError(e?.message || 'Не удалось загрузить фото');
    }
  }, [meId]);

  useEffect(() => { loadPhotos(); }, [loadPhotos, refreshKey]);

  useEffect(() => {
    api.getAvatarPrivacy()
      .then((p) => { setPrivacy(p); setPublicUrl(p.publicPhotoUrl || null); })
      .catch((e) => setError(e?.message || 'Не удалось загрузить приватность'));
  }, []);

  const run = async (fn) => {
    setBusy(true);
    setError('');
    try {
      await fn();
    } catch (e) {
      setError(e?.message || 'Ошибка');
    } finally {
      setBusy(false);
    }
  };

  const makeMain = (photo) => run(async () => {
    onProfile(await api.setMainPhoto(photo.id));
    await loadPhotos();
    onToast('Основное фото изменено');
  });

  const remove = (photo) => {
    if (!window.confirm('Удалить это фото?')) return;
    return run(async () => {
      const wasIdx = idx;
      onProfile(await api.deletePhoto(photo.id));
      const list = (await api.userPhotos(meId)) || [];
      setPhotos(list);
      setIdx(clampIndex(wasIdx, list.length));
      onToast('Фото удалено');
    });
  };

  const savePrivacy = (next) => run(async () => {
    const saved = await api.setAvatarPrivacy(buildPrivacyBody(next));
    setPrivacy({ ...next, ...saved });
    setPublicUrl(saved.publicPhotoUrl ?? next.publicPhotoUrl ?? null);
    onToast('Приватность фото сохранена');
  });

  const onPublicFile = (e) => {
    const file = e.target.files?.[0];
    e.target.value = '';
    if (!file) return;
    if (!ALLOWED.includes((file.type || '').toLowerCase())) { setError('Фото должно быть JPEG, PNG или WebP'); return; }
    if (file.size > MAX_BYTES) { setError('Фото больше 10 МБ'); return; }
    run(async () => {
      const res = await api.uploadPublicPhoto(file);
      setPublicUrl(res?.publicPhotoUrl || res?.url || res?.avatarUrl || null);
      const p = await api.getAvatarPrivacy();
      setPrivacy(p);
      setPublicUrl(p.publicPhotoUrl || null);
      onToast('Публичное фото обновлено');
    });
  };

  const removePublic = () => run(async () => {
    await api.deletePublicPhoto();
    setPublicUrl(null);
    setPrivacy((p) => (p ? { ...p, publicPhotoUrl: null } : p));
    onToast('Публичное фото удалено');
  });

  const current = photos[idx];
  const everybody = privacy ? privacy.visibility !== 'NOBODY' : true;
  const userKey = everybody ? 'denyUserIds' : 'allowUserIds';
  const chatKey = everybody ? 'denyChatIds' : 'allowChatIds';
  const people = peopleFromChats(chats, meId);

  return (
    <div className="field profile-photos">
      <span className="field-caption">История фото</span>
      {photos.length === 0 ? (
        <p className="modal-note">Фото пока нет.</p>
      ) : (
        <div className="photo-carousel">
          <button type="button" className="icon-button" aria-label="Предыдущее фото"
            onClick={() => setIdx(stepIndex(idx, -1, photos.length))} disabled={photos.length < 2}>‹</button>
          <img className="photo-carousel-img" src={current?.url} alt="" />
          <button type="button" className="icon-button" aria-label="Следующее фото"
            onClick={() => setIdx(stepIndex(idx, 1, photos.length))} disabled={photos.length < 2}>›</button>
        </div>
      )}
      {photos.length > 1 && (
        <div className="photo-dots">
          {photos.map((p, i) => (
            <button key={p.id} type="button" aria-label={`Фото ${i + 1}`}
              className={`photo-dot${i === idx ? ' active' : ''}`} onClick={() => setIdx(i)} />
          ))}
        </div>
      )}
      {current && (
        <div className="row">
          {idx === 0 ? (
            <span className="muted small-text">Основное</span>
          ) : (
            <button type="button" className="secondary-button compact" disabled={busy} onClick={() => makeMain(current)}>
              Сделать основным
            </button>
          )}
          <button type="button" className="link-button danger" disabled={busy} onClick={() => remove(current)}>
            Удалить фото
          </button>
        </div>
      )}

      <span className="field-caption">Кто видит моё фото</span>
      {privacy && (
        <>
          <div className="row">
            <label className="check-row">
              <input type="radio" name="avatar-visibility" checked={everybody} disabled={busy}
                onChange={() => savePrivacy({ ...privacy, visibility: 'EVERYBODY' })} /> Все
            </label>
            <label className="check-row">
              <input type="radio" name="avatar-visibility" checked={!everybody} disabled={busy}
                onChange={() => savePrivacy({ ...privacy, visibility: 'NOBODY' })} /> Никто
            </label>
          </div>
          <button type="button" className="link-button" onClick={() => setShowExc((v) => !v)}>
            {everybody ? 'Исключения: скрыть от…' : 'Исключения: показать…'}
          </button>
          {showExc && (
            <div className="photo-exceptions">
              <strong className="small-text">Люди</strong>
              {people.length === 0 && <span className="muted small-text">Нет собеседников</span>}
              {people.map((u) => (
                <label key={u.id} className="check-row">
                  <input type="checkbox" checked={(privacy[userKey] || []).includes(u.id)} disabled={busy}
                    onChange={() => savePrivacy({ ...privacy, [userKey]: toggleId(privacy[userKey], u.id) })} /> {u.name}
                </label>
              ))}
              <strong className="small-text">Чаты</strong>
              {(chats || []).map((c) => (
                <label key={c.id} className="check-row">
                  <input type="checkbox" checked={(privacy[chatKey] || []).includes(c.id)} disabled={busy}
                    onChange={() => savePrivacy({ ...privacy, [chatKey]: toggleId(privacy[chatKey], c.id) })} /> {chatLabel(c)}
                </label>
              ))}
            </div>
          )}
          <span className="field-caption">Публичное фото</span>
          <p className="modal-note">Его видят те, кому основное фото скрыто.</p>
          <div className="row">
            {publicUrl && <img className="photo-public-img" src={publicUrl} alt="" />}
            <label className="secondary-button compact">
              {publicUrl ? 'Заменить' : 'Загрузить'}
              <input type="file" hidden accept="image/jpeg,image/png,image/webp,.jpg,.jpeg,.png,.webp"
                onChange={onPublicFile} disabled={busy} />
            </label>
            {publicUrl && (
              <button type="button" className="link-button danger" disabled={busy} onClick={removePublic}>Удалить</button>
            )}
          </div>
        </>
      )}
      {error && <div className="alert alert-error">{error}</div>}
    </div>
  );
}
