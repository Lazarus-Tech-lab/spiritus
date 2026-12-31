// #693: inline-режим — триггер «@bot запрос» и фильтр типов результатов.

export const INLINE_TYPES = ['article', 'photo', 'gif', 'sticker', 'document'];

/** «@somebot запрос» -> {botUsername, query} | null (имя бота оканчивается на bot, дальше пробел). */
export function parseInlineTrigger(text) {
  const m = /^@(\w*bot) ([\s\S]*)$/i.exec(text || '');
  return m ? { botUsername: m[1], query: m[2] } : null;
}

/** Известные типы результатов; остальные пропускаем. */
export function filterInlineResults(results) {
  return (results || []).filter((r) => r && r.id != null && INLINE_TYPES.includes(r.type));
}

/** Известные результаты страницы с привязкой к её queryId (сервер регистрирует результаты под queryId страницы). */
export function tagInlineResults(results, queryId) {
  return filterInlineResults(results).map((r) => ({ ...r, queryId }));
}

/** Слить страницы выдачи (по id без дублей); каждый результат хранит queryId своей страницы. */
export function appendInlineResults(prev, next, queryId) {
  const seen = new Set(prev.map((r) => r.id));
  return prev.concat(tagInlineResults(next, queryId).filter((r) => !seen.has(r.id)));
}

/** Текст поля ввода для switch_inline_query: «@bot q». */
export function inlineText(botUsername, query) {
  return `@${botUsername} ${query || ''}`;
}
