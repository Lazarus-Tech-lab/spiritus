// #463: настройки эмодзи и недавние — localStorage (аналог SettingsStore на Android).
const K_SUGGEST = 'spiritus.emoji.suggest';
const K_AUTO = 'spiritus.emoji.autoReplace';
const K_TONE = 'spiritus.emoji.tone';
const K_RECENT = 'spiritus.emoji.recent';
const K_STICKER_SUGGEST = 'spiritus.sticker.suggest';
const K_ONLY_MINE = 'spiritus.sticker.onlyMine';
const K_STICKER_RECENT = 'spiritus.sticker.recent';
const K_STICKER_FAV = 'spiritus.sticker.favorites';
const RECENT_MAX = 30;

function read(key) {
  try { return window.localStorage.getItem(key); } catch { return null; }
}
function write(key, value) {
  try { window.localStorage.setItem(key, value); } catch { /* приватный режим — не критично */ }
}

export function loadEmojiPrefs() {
  return {
    suggest: read(K_SUGGEST) !== '0',
    autoReplace: read(K_AUTO) !== '0',
    tone: read(K_TONE) || '',
    stickerSuggest: read(K_STICKER_SUGGEST) !== '0', // #527: подсказки стикеров
    onlyMine: read(K_ONLY_MINE) === '1', // #527: подсказывать только из моих паков
  };
}

function readList(key) {
  try {
    const v = JSON.parse(read(key) || '[]');
    return Array.isArray(v) ? v.filter((x) => typeof x === 'string') : [];
  } catch { return []; }
}

/** #527: недавние/избранные стикеры — пары "packId:stickerId" (как Android SettingsStore). */
export const loadStickerRecents = () => readList(K_STICKER_RECENT);
export const loadStickerFavorites = () => readList(K_STICKER_FAV);

export function pushStickerRecent(list, pair) {
  const next = [pair, ...list.filter((p) => p !== pair)].slice(0, RECENT_MAX);
  write(K_STICKER_RECENT, JSON.stringify(next));
  return next;
}

export function toggleStickerFavorite(list, pair) {
  const next = list.includes(pair) ? list.filter((p) => p !== pair) : [pair, ...list];
  write(K_STICKER_FAV, JSON.stringify(next));
  return next;
}

export function saveEmojiPref(name, value) {
  if (name === 'stickerSuggest') write(K_STICKER_SUGGEST, value ? '1' : '0');
  else if (name === 'onlyMine') write(K_ONLY_MINE, value ? '1' : '0');
  else saveEmojiPrefBase(name, value);
}

function saveEmojiPrefBase(name, value) {
  if (name === 'suggest') write(K_SUGGEST, value ? '1' : '0');
  else if (name === 'autoReplace') write(K_AUTO, value ? '1' : '0');
  else if (name === 'tone') write(K_TONE, value || '');
}

export function loadRecents() {
  try {
    const v = JSON.parse(read(K_RECENT) || '[]');
    return Array.isArray(v) ? v.filter((x) => typeof x === 'string') : [];
  } catch { return []; }
}

/** Поднимает эмодзи в начало недавних, возвращает новый список. */
export function pushRecent(list, emoji) {
  const next = [emoji, ...list.filter((e) => e !== emoji)].slice(0, RECENT_MAX);
  write(K_RECENT, JSON.stringify(next));
  return next;
}
