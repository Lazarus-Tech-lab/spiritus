// #693: разбор replyMarkup ботов (JSON в стиле Telegram, snake_case) и выбор активной reply-клавиатуры.

/** Разобрать replyMarkup (строка JSON или объект) -> объект или null. Мусор не бросает. */
export function parseMarkup(raw) {
  if (raw == null || raw === '') return null;
  let v = raw;
  if (typeof raw === 'string') {
    try { v = JSON.parse(raw); } catch { return null; }
  }
  return v && typeof v === 'object' && !Array.isArray(v) ? v : null;
}

/** Тип действия кнопки или null, если неизвестный/пустой. */
export function buttonAction(btn) {
  if (!btn || typeof btn !== 'object' || typeof btn.text !== 'string') return null;
  if (typeof btn.callback_data === 'string') return { type: 'callback', data: btn.callback_data };
  if (typeof btn.url === 'string' && btn.url) return { type: 'url', url: btn.url };
  if (btn.copy_text && typeof btn.copy_text.text === 'string') return { type: 'copy', text: btn.copy_text.text };
  if (typeof btn.switch_inline_query_current_chat === 'string') {
    return { type: 'switchInline', query: btn.switch_inline_query_current_chat, currentChat: true };
  }
  if (typeof btn.switch_inline_query === 'string') {
    return { type: 'switchInline', query: btn.switch_inline_query, currentChat: false };
  }
  return null;
}

/** Ряды inline-кнопок: [[{text, action|null}]]; пустые ряды отбрасываются. */
export function inlineRows(raw) {
  const m = parseMarkup(raw);
  const rows = m && Array.isArray(m.inline_keyboard) ? m.inline_keyboard : [];
  return rows
    .filter(Array.isArray)
    .map((r) => r.filter((b) => b && typeof b.text === 'string').map((b) => ({ text: b.text, action: buttonAction(b) })))
    .filter((r) => r.length);
}

/** Ряды кнопок reply-клавиатуры -> [[string]]. Кнопка может быть строкой или {text}. */
export function replyRows(markup) {
  const rows = markup && Array.isArray(markup.keyboard) ? markup.keyboard : [];
  return rows
    .filter(Array.isArray)
    .map((r) => r.map((b) => (typeof b === 'string' ? b : b && b.text)).filter((t) => typeof t === 'string' && t))
    .filter((r) => r.length);
}

/**
 * Активная разметка чата: последнее сообщение бота (isBotSender), у которого replyMarkup задаёт
 * keyboard / remove_keyboard / force_reply. messages — по возрастанию времени.
 * Возвращает { kind: 'keyboard'|'force_reply', rows, resize, oneTime, placeholder, messageId } или null.
 */
export function activeReplyMarkup(messages, isBotSender) {
  for (let i = (messages || []).length - 1; i >= 0; i--) {
    const msg = messages[i];
    if (!msg || msg.deletedAt || !isBotSender(msg)) continue;
    const m = parseMarkup(msg.replyMarkup);
    if (!m) continue;
    if (m.remove_keyboard) return null;
    if (m.force_reply) {
      return { kind: 'force_reply', rows: [], resize: false, oneTime: false, placeholder: m.input_field_placeholder || '', messageId: msg.id };
    }
    const rows = replyRows(m);
    if (rows.length) {
      return {
        kind: 'keyboard',
        rows,
        resize: !!m.resize_keyboard,
        oneTime: !!m.one_time_keyboard,
        placeholder: m.input_field_placeholder || '',
        messageId: msg.id,
      };
    }
  }
  return null;
}

/** Ответ callback -> действие UI: { kind: 'toast'|'alert'|'url'|'none', text, url }. */
export function callbackOutcome(res) {
  if (res && typeof res.url === 'string' && res.url) return { kind: 'url', url: res.url, text: res.text || '' };
  if (res && res.text) return { kind: res.showAlert ? 'alert' : 'toast', text: res.text, url: '' };
  return { kind: 'none', text: '', url: '' };
}

/** Фильтр команд по префиксу. */
export function filterCommands(commands, prefix) {
  const p = String(prefix || '').replace(/^\//, '').toLowerCase();
  return (commands || []).filter((c) => c && c.command && String(c.command).toLowerCase().startsWith(p));
}

/** Текст команды: в GROUP — /cmd@bot, иначе /cmd. */
export function formatCommand(cmd, chatType) {
  const base = `/${String(cmd.command).replace(/^\//, '')}`;
  return chatType === 'GROUP' && cmd.botUsername ? `${base}@${cmd.botUsername}` : base;
}

/** Триггер подсказок команд: «/» в начале строки без пробела -> префикс, иначе null. */
export function commandTrigger(text) {
  const m = /^\/([A-Za-z0-9_]*)$/.exec(text || '');
  return m ? m[1] : null;
}
