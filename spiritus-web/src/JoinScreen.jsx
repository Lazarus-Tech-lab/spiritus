import { useEffect, useRef, useState } from 'react';
import { api } from './lib/api.js';
import { joinErrorText, joinLabels } from './lib/joinLink.js';

// #549: страница /join/<токен> для залогиненного пользователя: превью чата и вступление.
// autoJoin — пришли неавторизованными и только что вошли: вступаем сразу, без лишнего клика.
export default function JoinScreen({ token, autoJoin, onJoined, onClose }) {
  const [preview, setPreview] = useState(null);
  const [error, setError] = useState(null);
  const [busy, setBusy] = useState(false);
  const autoDone = useRef(false);

  const join = async (p) => {
    setBusy(true);
    setError(null);
    try {
      const chat = await api.joinByInviteLink(token);
      onJoined(chat || { id: p?.chatId });
    } catch (err) {
      setError(joinErrorText(err));
    } finally {
      setBusy(false);
    }
  };

  useEffect(() => {
    let cancelled = false;
    api.previewInviteLink(token)
      .then((p) => {
        if (cancelled) return;
        setPreview(p);
        if (autoJoin && !autoDone.current) {
          autoDone.current = true;
          join(p);
        }
      })
      .catch((err) => { if (!cancelled) setError(joinErrorText(err)); });
    return () => { cancelled = true; };
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [token]);

  const labels = joinLabels(preview?.type);
  return (
    <div className="auth-layout">
      <main className="auth-main">
        <div className="auth-card join-card">
          <h2>Приглашение</h2>
          {!preview && !error && <p>Загружаем приглашение…</p>}
          {preview && (
            <>
              <div className="invite-head">
                {preview.avatarUrl
                  ? <img className="invite-avatar" src={preview.avatarUrl} alt="" />
                  : <div className="invite-avatar invite-avatar-ph">{(preview.title || '?').slice(0, 1)}</div>}
                <div>
                  <div className="invite-title">{preview.title}</div>
                  <div className="invite-kind">
                    {labels.kind} · участников: {preview.participantsCount ?? 0}
                  </div>
                </div>
              </div>
              {preview.alreadyMember
                ? <p>Вы уже участник этого чата.</p>
                : null}
              <button
                type="button"
                className="primary-button"
                disabled={busy}
                onClick={() => (preview.alreadyMember ? onJoined({ id: preview.chatId }) : join(preview))}
              >
                {preview.alreadyMember ? 'Открыть чат' : busy ? 'Вступаем…' : labels.action}
              </button>
            </>
          )}
          {error && <div className="alert alert-error">{error}</div>}
          <button type="button" className="link-button" onClick={onClose}>К моим чатам</button>
        </div>
      </main>
    </div>
  );
}
