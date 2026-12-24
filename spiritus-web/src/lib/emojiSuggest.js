// #463: порт core/EmojiSuggest.kt (Android) — подсказки эмодзи над полем ввода: триггер, ранжирование, автозамена.
import { emoticonFor, norm, search, searchKey, EMOTICONS } from './emojiSearch.js';

const COLON_WORD = /^:[\p{L}\p{N}_+-]{2,}:?$/u;
const PLAIN_WORD = /^[\p{L}\p{N}_-]{2,}$/u;
const COLON_NAME = /^:([a-z0-9_+-]+):$/;

/** Слово перед курсором: start..cursor — диапазон замены, query — что искать (без `:` у COLON). */
export function triggerBeforeCursor(text, cursor) {
  if (cursor <= 0 || cursor > text.length) return null;
  let s = cursor;
  while (s > 0 && !/\s/.test(text[s - 1])) s--;
  const word = text.slice(s, cursor);
  if (!word || word.startsWith('@')) return null;
  let kind;
  if (emoticonFor(word)) kind = 'EMOTICON';
  else if (COLON_WORD.test(word)) kind = 'COLON';
  else if (PLAIN_WORD.test(word)) kind = 'WORD';
  else return null;
  return { start: s, word, kind, end: cursor, query: kind === 'COLON' ? word.replace(/^:+|:+$/g, '') : word };
}

function startsAtWord(text, q) {
  return text.startsWith(q) || text.includes(` ${q}`) || text.includes(`-${q}`) || text.includes(`_${q}`);
}

function textMatches(s, q) {
  const n = norm(s || '');
  return n === q || startsAtWord(n, q);
}

/**
 * Порядок: свои (имя/слово/основной эмодзи) → стандартные (недавние → точные → остальные) →
 * свои с совпавшим только дополнительным эмодзи. Одинаковые имена в разных паках — все варианты.
 * customs: [{ packId, stickerId, name, emojis[], keywords[], rev? }].
 * Результат: [{ type: 'standard', emoji } | { type: 'custom', item }].
 */
export function rank(dict, trigger, recents = [], customs = [], limit = 30) {
  const q = norm(trigger.query);
  if (!q) return [];
  const found = search(dict, trigger.query);
  const foundKeys = new Set(found.map((e) => searchKey(e.emoji)));
  const isExact = (e) => trigger.kind === 'EMOTICON' || e.nameNorm === q || e.shortNorm === q || e.kwNorm.includes(q);
  const recentIdx = new Map(recents.map((r, i) => [searchKey(r), i]));
  const recentPart = found.filter((e) => recentIdx.has(searchKey(e.emoji)))
    .sort((a, b) => recentIdx.get(searchKey(a.emoji)) - recentIdx.get(searchKey(b.emoji)));
  const rest = found.filter((e) => !recentIdx.has(searchKey(e.emoji)));
  const standard = [...recentPart, ...rest.filter(isExact), ...rest.filter((e) => !isExact(e))]
    .map((e) => ({ type: 'standard', emoji: e.emoji }));

  const main = [];
  const extra = [];
  for (const c of customs) {
    const byText = trigger.kind !== 'EMOTICON'
      && (textMatches(c.name, q) || (c.keywords || []).some((k) => textMatches(k, q)));
    const keys = (c.emojis || []).map(searchKey);
    if (byText || (keys.length && foundKeys.has(keys[0]))) main.push({ type: 'custom', item: c });
    else if (keys.slice(1).some((k) => foundKeys.has(k))) extra.push({ type: 'custom', item: c });
  }
  // точное совпадение имени — выше внутри своих (Array.sort стабилен)
  const mainSorted = [...main].sort((a, b) => (norm(a.item.name || '') === q ? 0 : 1) - (norm(b.item.name || '') === q ? 0 : 1));
  return [...mainSorted, ...standard, ...extra].slice(0, limit);
}

/**
 * Автозамена: диапазоны токенов, ставших эмодзи — точная текстовка или `:short_name:`.
 * onlyEndingAt — только токен, заканчивающийся на этой позиции (пробел после слова); null — все.
 * Результат: [[start, end, emoji]].
 */
export function autoReplaceRanges(text, dict, onlyEndingAt = null) {
  const out = [];
  let byShort = null;
  let i = 0;
  while (i < text.length) {
    if (/\s/.test(text[i])) { i++; continue; }
    let j = i;
    while (j < text.length && !/\s/.test(text[j])) j++;
    if (onlyEndingAt === null || j === onlyEndingAt) {
      const tok = text.slice(i, j);
      let emo = Object.hasOwn(EMOTICONS, tok) ? EMOTICONS[tok][0] : undefined;
      if (!emo) {
        const m = COLON_NAME.exec(tok.toLowerCase());
        if (m) {
          byShort ||= new Map(dict.map((e) => [e.shortName.toLowerCase(), e.emoji]));
          emo = byShort.get(m[1]);
        }
      }
      if (emo) out.push([i, j, emo]);
    }
    i = j;
  }
  return out;
}

/**
 * #498: автозамена только когда пользователь ввёл пробел (вставка ровно одного пробела перед курсором).
 * Backspace, смена курсора, вставка/замена фрагмента — не триггер: стёртая замена не возвращается.
 */
export function isSpaceTyped(prev, cur, cursor) {
  if (cur.length !== prev.length + 1 || cursor < 1 || cursor > cur.length || cur[cursor - 1] !== ' ') return false;
  return cur.slice(0, cursor - 1) + cur.slice(cursor) === prev;
}

/** Токен своего смайлика для текста сообщения: <:😀:packId:stickerId> (emoji = emojis[0]). */
export function customEmojiToken(sticker, packId) {
  const emoji = (sticker.emojis && sticker.emojis[0]) || sticker.emoji || '🙂';
  return `<:${emoji}:${packId || sticker.packId}:${sticker.id}>`;
}
