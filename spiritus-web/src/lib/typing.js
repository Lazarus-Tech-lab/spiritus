// #539: логика индикатора «печатает…» — порт ui/ChatTyping.kt (Android).
// Отправка: POST /api/chats/{chatId}/typing (#4, TypingController) не чаще раза в 4 с;
// показ: SSE-событие chat.typing { chatId, actorId, … } гаснет через TYPING_TTL_MS без новых событий.

/** Троттлинг своего typing: не чаще раза в 4 с (бэк принимает не чаще этого). */
export const TYPING_SEND_INTERVAL_MS = 4000;

/** Сколько показываем «печатает…» после последнего события chat.typing. */
export const TYPING_TTL_MS = 5000;

/**
 * Подпись «печатает…»: DIRECT/SECRET — «печатает…» без имени; в группах — с именами авторов:
 * одно — «Аня печатает…»; два — «Аня и Борис печатают…»; три и больше — «Аня и ещё N печатают…»
 * (форма глагола — по N, как plurals chat_typing_and_more на Android); пустое/неизвестное имя —
 * «Кто-то печатает…». Пустой список → null (подпись не показывать).
 * [names] — имена печатающих (порядок — по появлению в чате); пустые/неизвестные не показываем.
 */
export function typingLabel(names, isPrivate) {
  if (!names?.length) return null;
  if (isPrivate) return 'печатает…';
  const known = [...new Set(names.map((n) => (n || '').trim()).filter(Boolean))];
  if (!known.length) return 'Кто-то печатает…';
  if (known.length === 1) return `${known[0]} печатает…`;
  if (known.length === 2) return `${known[0]} и ${known[1]} печатают…`;
  const more = known.length - 1;
  const verb = more % 10 === 1 && more % 100 !== 11 ? 'печатает' : 'печатают';
  return `${known[0]} и ещё ${more} ${verb}…`;
}