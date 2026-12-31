// #693: карточка «Начать» в пустом DIRECT с ботом. #710: описание бота (botDescription) — если непустое.
export default function BotStartCard({ name, description, busy, onStart }) {
  const text = typeof description === 'string' ? description.trim() : '';
  return (
    <div className="bot-start-card">
      <strong>{name}</strong>
      <small className="muted">бот</small>
      {text && <p className="bot-start-desc" style={{ whiteSpace: 'pre-wrap', margin: '4px 0' }}>{text}</p>}
      <button type="button" className="bot-start-btn" disabled={busy} onClick={onStart}>Начать</button>
    </div>
  );
}
