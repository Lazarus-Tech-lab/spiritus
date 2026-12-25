import { useState } from 'react';
import { canManageTopic } from './lib/topics.js';

// #578: список тем форума-группы + создание/переименование/закрытие/удаление.
export default function ForumTopics({ topics, loading, error, role, meId, onOpen, onCreate, onRename, onToggleClosed, onDelete }) {
  const [title, setTitle] = useState('');
  const [busy, setBusy] = useState(false);

  const submit = async (e) => {
    e.preventDefault();
    const value = title.trim();
    if (!value || busy) return;
    setBusy(true);
    try {
      await onCreate(value);
      setTitle('');
    } finally {
      setBusy(false);
    }
  };

  return (
    <section className="messages-scroll forum-topics">
      <form className="row" onSubmit={submit}>
        <input
          aria-label="Название новой темы"
          value={title}
          maxLength={128}
          onChange={(e) => setTitle(e.target.value)}
          placeholder="Новая тема…"
        />
        <button type="submit" className="secondary-button" disabled={busy || !title.trim()}>Создать</button>
      </form>
      {loading && <p className="muted center">Загружаем темы…</p>}
      {error && <div className="alert alert-error">{error}</div>}
      <ul className="participant-list">
        {(topics || []).map((topic) => {
          const manage = canManageTopic(topic, role, meId);
          return (
            <li key={topic.id}>
              <button type="button" className="chat-title-block" onClick={() => onOpen(topic)}>
                <span className="participant-text">
                  <strong>
                    {topic.iconEmoji ? `${topic.iconEmoji} ` : ''}
                    {topic.general ? 'General' : topic.title}
                    {topic.closed ? ' 🔒' : ''}
                  </strong>
                  {topic.lastMessage && (
                    <small>{topic.lastMessage.body || (topic.lastMessage.deleted ? 'Сообщение удалено' : 'Вложение')}</small>
                  )}
                </span>
              </button>
              {topic.unreadCount > 0 && <span className="role-badge owner">{topic.unreadCount}</span>}
              {manage && (
                <>
                  <button type="button" className="link-button" onClick={() => onRename(topic)}>Переименовать</button>
                  <button type="button" className="link-button" onClick={() => onToggleClosed(topic)}>
                    {topic.closed ? 'Открыть' : 'Закрыть'}
                  </button>
                  <button type="button" className="link-button danger" onClick={() => onDelete(topic)}>Удалить</button>
                </>
              )}
            </li>
          );
        })}
      </ul>
    </section>
  );
}
