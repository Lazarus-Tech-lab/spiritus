// #527: чистая логика стикеров/смайликов (форма смайлика, подсказки стикеров, порядок паков, кэш).
import { norm, searchKey } from './emojiSearch.js';

export const GIF_PACK_TITLE = 'GIF';
export const PACKS_MAX_AGE_MS = 5 * 60 * 1000;
const NAME_RE = /^[\p{L}\p{N}_]+$/u;

/** Пара "packId:stickerId" (формат Android SettingsStore). */
export const pairOf = (packId, stickerId) => `${packId}:${stickerId}`;

/** Ключевые слова из строки через запятую/перевод строки: trim, без дублей (без регистра). */
export function parseList(text) {
  const seen = new Set();
  const out = [];
  for (const raw of (text || '').split(/[,\n]+/)) {
    const v = raw.trim();
    if (!v || seen.has(v.toLowerCase())) continue;
    seen.add(v.toLowerCase());
    out.push(v);
  }
  return out;
}

/** Эмодзи из строки: каждый графем-кластер — отдельный эмодзи (пробелы/запятые игнорируются). */
export function parseEmojis(text) {
  const seg = typeof Intl !== 'undefined' && Intl.Segmenter ? new Intl.Segmenter(undefined, { granularity: 'grapheme' }) : null;
  const parts = seg ? [...seg.segment(text || '')].map((s) => s.segment) : Array.from(text || '');
  return parts.map((p) => p.trim()).filter((p) => p && p !== ',');
}

/**
 * Валидация формы смайлика (как бэк): name 2–32 (буквы/цифры/_), emojis ≥1, keywords ≤20.
 * existingNames — имена в паке (без регистра); selfName — имя редактируемого (не считается дублем).
 * Возвращает { name?, emojis?, keywords?, file? } — пустой объект = ок.
 */
export function validateEmojiForm({ name, emojis, keywords, file, isNew }, existingNames = [], selfName = '') {
  const errors = {};
  const n = (name || '').trim();
  if (n.length < 2 || n.length > 32) errors.name = 'Имя: от 2 до 32 символов';
  else if (!NAME_RE.test(n)) errors.name = 'Имя: только буквы, цифры и _';
  else if (existingNames.some((x) => x.toLowerCase() === n.toLowerCase()) && n.toLowerCase() !== (selfName || '').toLowerCase()) {
    errors.name = 'Смайлик с таким именем уже есть в паке';
  }
  if (!emojis || emojis.length < 1) errors.emojis = 'Нужен хотя бы один эмодзи';
  if (keywords && keywords.length > 20) errors.keywords = 'Не больше 20 ключевых слов';
  if (isNew && !file) errors.file = 'Выберите файл PNG, WebP или GIF';
  else if (file && !/^image\/(png|webp|gif)$/.test(file.type || '')) errors.file = 'Допустимы только PNG, WebP и GIF';
  return errors;
}

/** Ошибка дубля имени от сервера → поле name. */
export function isDuplicateNameError(err) {
  const m = `${err?.code || ''} ${err?.message || ''}`.toLowerCase();
  return /duplicate|already|exist|дубл|уже есть|уже существ/.test(m);
}

/** Переставляет элемент from → to (индексы), возвращает новый массив. */
export function moveItem(list, from, to) {
  if (from === to || from < 0 || to < 0 || from >= list.length || to >= list.length) return list;
  const next = list.slice();
  const [it] = next.splice(from, 1);
  next.splice(to, 0, it);
  return next;
}

/** Id паков в новом порядке; null, если порядок не изменился. */
export function orderIfChanged(before, after) {
  const a = before.map((p) => p.id);
  const b = after.map((p) => p.id);
  return a.length === b.length && a.every((v, i) => v === b[i]) ? null : b;
}

/** Кэш устарел (нет метки или старше maxAge). */
export function isStale(loadedAt, now = Date.now(), maxAge = PACKS_MAX_AGE_MS) {
  return !loadedAt || now - loadedAt > maxAge;
}

/** Поиск своих смайликов по имени/ключевым словам: регистр и ё=е не важны. */
export function matchCustoms(packs, query) {
  const q = norm(query || '');
  if (!q) return [];
  return packs.flatMap(({ pack, stickers }) => stickers
    .filter((s) => norm(s.name || '').includes(q) || (s.keywords || []).some((k) => norm(k).startsWith(q)))
    .map((s) => ({ pack, s })));
}

/** Личный пак GIF (свой, по названию) — как Android. */
export function findGifPack(myPacks, selfId) {
  return myPacks.find((p) => p.title === GIF_PACK_TITLE && (!selfId || p.ownerId === selfId)) || null;
}

/** Запрос для подсказки стикеров: ровно одно слово или один эмодзи (иначе null). */
export function stickerQuery(draft) {
  const t = (draft || '').trim();
  if (!t || /\s/.test(t) || t.length > 32) return null;
  return t;
}

/**
 * Подсказки стикеров по одному слову/эмодзи. Источники по приоритету:
 * недавние → избранные → установленные → публичные. Без дублей; стикер совпадает по любому из emojis,
 * по имени или по ключевому слову (ё=е, начало слова). Элементы: { packId, sticker, source }.
 * packs: [{ pack, stickers }] установленные; publicPacks — то же для публичных.
 */
export function suggestStickers(query, { recents = [], favorites = [], packs = [], publicPacks = [], onlyMine = false, limit = 20 } = {}) {
  const q = stickerQuery(query);
  if (!q) return [];
  const qn = norm(q);
  const qk = searchKey(q);
  const matches = (s) => (s.emojis?.length ? s.emojis : (s.emoji ? [s.emoji] : [])).some((e) => searchKey(e) === qk)
    || (qn.length >= 2 && (norm(s.name || '').startsWith(qn) || (s.keywords || []).some((k) => norm(k).startsWith(qn))));
  const all = [];
  const index = new Map();
  const add = (list, source) => list.forEach(({ pack, stickers }) => stickers.forEach((s) => {
    const key = pairOf(pack.id, s.id);
    if (!index.has(key)) { index.set(key, { packId: pack.id, sticker: s, source }); all.push(key); }
  }));
  add(packs, 'installed');
  if (!onlyMine) add(publicPacks, 'public');
  const rank = (key) => {
    const r = recents.indexOf(key);
    if (r >= 0) return [0, r];
    const f = favorites.indexOf(key);
    if (f >= 0) return [1, f];
    return [index.get(key).source === 'installed' ? 2 : 3, 0];
  };
  return all
    .filter((k) => matches(index.get(k).sticker))
    .map((k, i) => ({ k, r: rank(k), i }))
    .sort((a, b) => a.r[0] - b.r[0] || a.r[1] - b.r[1] || a.i - b.i)
    .slice(0, limit)
    .map(({ k, r }) => ({ ...index.get(k), source: ['recent', 'favorite', 'installed', 'public'][r[0]] }));
}
