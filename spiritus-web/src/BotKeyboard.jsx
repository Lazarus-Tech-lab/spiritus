import { inlineRows } from './lib/botMarkup.js';

// #693: inline-кнопки под сообщением бота и reply-клавиатура над полем ввода.

/** Кнопки replyMarkup.inline_keyboard. Неизвестный тип/битый JSON — кнопка неактивна (или ничего). */
export function InlineButtons({ markup, busyKey, onPress }) {
  const rows = inlineRows(markup);
  if (!rows.length) return null;
  return (
    <div className="bot-inline-rows">
      {rows.map((row, ri) => (
        <div className="bot-inline-row" key={ri}>
          {row.map((b, bi) => {
            const key = `${ri}:${bi}`;
            const busy = busyKey === key;
            return (
              <button
                type="button"
                key={bi}
                className="bot-inline-btn"
                disabled={!b.action || busy}
                onClick={(e) => { e.stopPropagation(); onPress(b.action, key); }}
              >
                {b.text}{busy ? ' …' : ''}
                {b.action?.type === 'url' && ' ↗'}
              </button>
            );
          })}
        </div>
      ))}
    </div>
  );
}

/** Reply-клавиатура: нажатие отправляет текст кнопки. */
export function ReplyKeyboard({ markup, disabled, onPress }) {
  if (!markup || markup.kind !== 'keyboard') return null;
  return (
    <div className={`bot-reply-kb ${markup.resize ? 'resize' : ''}`} role="group" aria-label="Клавиатура бота">
      {markup.rows.map((row, ri) => (
        <div className="bot-reply-row" key={ri}>
          {row.map((text, bi) => (
            <button type="button" key={bi} className="bot-reply-btn" disabled={disabled} onClick={() => onPress(text)}>
              {text}
            </button>
          ))}
        </div>
      ))}
    </div>
  );
}
