import { useCallback, useEffect, useState } from 'react';
import { api } from './lib/api.js';
import { sessionDeviceLabel, sortSessions } from './lib/sessions.js';
import Icon from './Icon.jsx';

// #550: раздел «Устройства» — активные сессии, завершение (с подтверждением), «Выйти на всех устройствах».
// Завершение текущей сессии и logout-all → onLoggedOut (выход на экран авторизации).

function formatActivity(iso) {
  if (!iso) return '';
  return new Intl.DateTimeFormat('ru-RU', { day: 'numeric', month: 'short', hour: '2-digit', minute: '2-digit' }).format(new Date(iso));
}

export default function SessionsManager({ onClose, onLoggedOut, onToast }) {
  const [sessions, setSessions] = useState(null);
  const [error, setError] = useState('');
  const [busy, setBusy] = useState(false);

  const load = useCallback(async () => {
    try {
      setSessions(sortSessions(await api.listSessions()));
      setError('');
    } catch (e) {
      setError(e?.message || 'Не удалось загрузить устройства');
    }
  }, []);

  useEffect(() => { load(); }, [load]);

  const revoke = async (s) => {
    const label = sessionDeviceLabel(s);
    const text = s.current
      ? 'Завершить текущую сессию? Вы выйдете из аккаунта на этом устройстве.'
      : `Завершить сессию «${label}»?`;
    if (!window.confirm(text)) return;
    setBusy(true);
    try {
      await api.revokeSession(s.id);
      if (s.current) { onLoggedOut(); return; }
      onToast?.('Сессия завершена');
      await load();
    } catch (e) {
      setError(e?.message || 'Не удалось завершить сессию');
    } finally {
      setBusy(false);
    }
  };

  const revokeAll = async () => {
    if (!window.confirm('Выйти на всех устройствах, включая это?')) return;
    setBusy(true);
    try {
      await api.logoutAll();
      onLoggedOut();
    } catch (e) {
      setError(e?.message || 'Не удалось выйти на всех устройствах');
      setBusy(false);
    }
  };

  return (
    <div className="modal-backdrop" onClick={onClose}>
      <div className="modal settings-sheet" onClick={(e) => e.stopPropagation()}>
        <div className="modal-header">
          <h2>Устройства</h2>
          <button type="button" className="icon-button" onClick={onClose} aria-label="Закрыть"><Icon name="close" /></button>
        </div>
        {error && <p className="error" role="alert">{error}</p>}
        {sessions === null && !error && <p className="muted">Загрузка…</p>}
        <section className="settings-card">
          {sessions?.map((s) => (
            <div key={s.id} className="settings-row session-row">
              <span className="session-info">
                <span>{sessionDeviceLabel(s)}{s.current && <b className="session-current"> · это устройство</b>}</span>
                <small className="muted">
                  {s.current ? 'Активна сейчас' : `Активность: ${formatActivity(s.lastActivityAt)}`}
                  {s.ipAddress ? ` · ${s.ipAddress}` : ''}
                </small>
              </span>
              <button type="button" className="secondary-button" disabled={busy} onClick={() => revoke(s)}>Завершить</button>
            </div>
          ))}
          {sessions?.length === 0 && <p className="muted">Активных сессий нет</p>}
        </section>
        <button type="button" className="danger-button" disabled={busy} onClick={revokeAll}>Выйти на всех устройствах</button>
      </div>
    </div>
  );
}
