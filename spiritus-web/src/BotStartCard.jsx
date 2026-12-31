// #693: карточка «Начать» в пустом DIRECT с ботом. Описание бота сервер не отдаёт — карточка без него.
export default function BotStartCard({ name, busy, onStart }) {
  return (
    <div className="bot-start-card">
      <strong>{name}</strong>
      <small className="muted">бот</small>
      <button type="button" className="bot-start-btn" disabled={busy} onClick={onStart}>Начать</button>
    </div>
  );
}
