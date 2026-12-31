// #693: список команд ботов чата — меню кнопки «/» и подсказки при вводе «/» в начале строки.
// Закрытый список ничего не рендерит и не перехватывает клавиши (Enter/Esc остаются у композера).
export default function BotCommands({ items, onPick }) {
  if (!items || !items.length) return null;
  return (
    <div className="bot-commands" role="listbox" aria-label="Команды бота">
      {items.map((c) => (
        <button
          type="button"
          role="option"
          key={`${c.botUserId || c.botUsername}:${c.command}`}
          className="bot-command"
          onClick={() => onPick(c)}
        >
          <strong>/{c.command}</strong>
          {c.botUsername && <small className="muted"> @{c.botUsername}</small>}
          {c.description && <span className="bot-command-desc">{c.description}</span>}
        </button>
      ))}
    </div>
  );
}
