import { useState } from 'react';
import { api } from './lib/api.js';
import { validatePasswordChange, passwordErrorText } from './lib/password.js';
import Icon from './Icon.jsx';

// #704: смена пароля. Бэк отзывает остальные сессии, текущая остаётся.
export default function ChangePasswordForm({ onClose, onToast }) {
  const [current, setCurrent] = useState('');
  const [next, setNext] = useState('');
  const [repeat, setRepeat] = useState('');
  const [error, setError] = useState('');
  const [busy, setBusy] = useState(false);

  const submit = async (e) => {
    e.preventDefault();
    const problem = validatePasswordChange(current, next, repeat);
    if (problem) { setError(problem); return; }
    setBusy(true);
    setError('');
    try {
      await api.changePassword(current, next);
      onToast?.('Пароль изменён. Другие устройства вышли из аккаунта');
      onClose();
    } catch (err) {
      setError(passwordErrorText(err));
      setBusy(false);
    }
  };

  return (
    <div className="modal-backdrop" onClick={onClose}>
      <form className="modal settings-sheet" onClick={(e) => e.stopPropagation()} onSubmit={submit}>
        <div className="modal-header">
          <h2>Смена пароля</h2>
          <button type="button" className="icon-button" onClick={onClose} aria-label="Закрыть"><Icon name="close" /></button>
        </div>
        {error && <p className="error" role="alert">{error}</p>}
        <input type="password" autoComplete="current-password" placeholder="Текущий пароль" value={current} onChange={(e) => setCurrent(e.target.value)} />
        <input type="password" autoComplete="new-password" placeholder="Новый пароль (8–72 символа)" value={next} onChange={(e) => setNext(e.target.value)} />
        <input type="password" autoComplete="new-password" placeholder="Повторите новый пароль" value={repeat} onChange={(e) => setRepeat(e.target.value)} />
        <button type="submit" className="primary-button" disabled={busy}>Сменить пароль</button>
      </form>
    </div>
  );
}
