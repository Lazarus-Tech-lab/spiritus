// #463: порт core/EmojiSearch.kt (Android) — словарь эмодзи CLDR ru+en и поиск по нему.
// Словарь public/emoji_dict.tsv (копия asset Android): эмодзи ⇥ группа ⇥ short_name ⇥ имя_ru ⇥ слова через '|' ⇥ вариант с оттенком.

export const TONES = ['🏻', '🏼', '🏽', '🏾', '🏿'];

export const GROUPS = ['Смайлы и эмоции', 'Люди', 'Животные и природа', 'Еда и напитки', 'Путешествия', 'Занятия', 'Предметы', 'Символы', 'Флаги'];

/** Текстовки → эмодзи (первый — основной). */
export const EMOTICONS = {
  ':)': ['🙂', '😊'], ':-)': ['🙂', '😊'], '=)': ['🙂', '😊'],
  '(:': ['🙂'], ':(': ['🙁', '😞'], ':-(': ['🙁', '😞'],
  ':D': ['😃', '😄'], ':-D': ['😃', '😄'], xD: ['😆'], XD: ['😆'],
  ';)': ['😉'], ';-)': ['😉'], '<3': ['❤️'], '</3': ['💔'],
  ':P': ['😛'], ':p': ['😛'], ':-P': ['😛'], ';P': ['😜'],
  ':O': ['😮'], ':o': ['😮'], ':-O': ['😮'], ':*': ['😘'],
  ":'(": ['😢'], ':/': ['😕'], ':-/': ['😕'], ':|': ['😐'],
  ':-|': ['😐'], 'B)': ['😎'], '8)': ['😎'], 'O:)': ['😇'],
  '>:(': ['😠'], ':@': ['😠'], '-_-': ['😑'], '^^': ['😊'],
  '^_^': ['😊'], ':3': ['😺'], '(y)': ['👍'], '(n)': ['👎'],
};

export function emoticonFor(word) {
  if (Object.hasOwn(EMOTICONS, word)) return EMOTICONS[word];
  const l = word.toLowerCase();
  return Object.hasOwn(EMOTICONS, l) ? EMOTICONS[l] : undefined;
}

const POPULAR = ['❤️', '👍', '🔥', '😂', '😊', '🙂', '😍', '😘', '😭', '😢', '🙏', '👏', '🎉', '😉', '😎', '🤔', '👎', '😡', '🥰', '🤣'];
const popularRank = new Map(POPULAR.map((e, i) => [e, i]));

/** Нижний регистр, ё→е, лишние пробелы схлопнуты. */
export function norm(s) {
  return s.trim().toLowerCase().replace(/ё/g, 'е').replace(/\s+/g, ' ');
}

/** Запись словаря с предвычисленными нормализованными полями. */
export function makeEntry(emoji, group, shortName, nameRu, keywords, toneVariant = null) {
  return {
    emoji, group, shortName, nameRu, keywords, toneVariant,
    nameNorm: norm(nameRu),
    shortNorm: norm(shortName.replace(/_/g, ' ')),
    kwNorm: keywords.map(norm),
  };
}

/** Эмодзи с выбранным оттенком (пусто — без оттенка). */
export function withTone(entry, tone) {
  if (!entry.toneVariant || !tone) return entry.emoji;
  return entry.toneVariant.replaceAll(TONES[0], tone);
}

/** Разбор текста словаря: строки с '#' — комментарии. */
export function parseDict(text) {
  const out = [];
  for (const line of text.split('\n')) {
    if (!line || line.startsWith('#')) continue;
    const f = line.replace(/\r$/, '').split('\t');
    if (f.length < 5) continue;
    out.push(makeEntry(f[0], parseInt(f[1], 10) || 0, f[2], f[3], f[4] ? f[4].split('|') : [], f[5] || null));
  }
  return out;
}

function startsAtWord(text, q) {
  return text.startsWith(q) || text.includes(` ${q}`) || text.includes(`-${q}`);
}

/**
 * Поиск по названию и ключевым словам (ru и en): по началу слова, регистр и ё/е не важны.
 * Порядок: текстовка → название целиком → ключевое слово целиком → начало названия → начало ключевого слова;
 * внутри уровня — популярные, затем порядок словаря.
 */
export function search(dict, query, limit = Infinity) {
  const raw = query.trim();
  if (!raw) return [];
  const byEmoji = new Map(dict.map((e) => [e.emoji, e]));
  const head = (emoticonFor(raw) || []).map((e) => byEmoji.get(e)).filter(Boolean);
  const q = norm(raw.replace(/^:+|:+$/g, ''));
  if (!q) return head.slice(0, limit);
  const tiers = [[], [], [], []];
  const seen = new Set(head.map((e) => e.emoji));
  for (const e of dict) {
    if (seen.has(e.emoji)) continue;
    let tier;
    if (e.nameNorm === q || e.shortNorm === q) tier = 0;
    else if (e.kwNorm.includes(q)) tier = 1;
    else if (startsAtWord(e.nameNorm, q) || startsAtWord(e.shortNorm, q)) tier = 2;
    else if (e.kwNorm.some((k) => startsAtWord(k, q))) tier = 3;
    else continue;
    tiers[tier].push(e);
  }
  const rank = (e) => (popularRank.has(e.emoji) ? popularRank.get(e.emoji) : Infinity);
  // внутри уровня — популярные первыми, остальные в порядке словаря (индекс — для стабильности)
  const sorted = tiers.flatMap((t) => t
    .map((e, i) => [e, i])
    .sort((a, b) => (rank(a[0]) === rank(b[0]) ? a[1] - b[1] : rank(a[0]) < rank(b[0]) ? -1 : 1))
    .map((p) => p[0]));
  return [...head, ...sorted].slice(0, limit);
}

/** Ключ поиска: без вариационного селектора и оттенка кожи (core/EmojiMatch.searchKey). */
export function searchKey(emoji) {
  let out = '';
  for (const ch of emoji) {
    const cp = ch.codePointAt(0);
    if (cp === 0xfe0f || (cp >= 0x1f3fb && cp <= 0x1f3ff)) continue;
    out += ch;
  }
  return out;
}

let dictPromise = null;
/** Ленивая загрузка словаря при первом обращении (не входит в JS-бандл). */
export function loadDict(fetchFn = fetch) {
  if (!dictPromise) {
    dictPromise = fetchFn('/emoji_dict.tsv')
      .then((r) => { if (!r.ok) throw new Error(`emoji_dict ${r.status}`); return r.text(); })
      .then(parseDict)
      .catch((e) => { dictPromise = null; throw e; });
  }
  return dictPromise;
}
