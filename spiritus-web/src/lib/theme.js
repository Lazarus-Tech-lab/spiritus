// #541: веб-темы — системная/светлая/тёмная и размер текста.
// Чистые функции без DOM (тестируются через node --test). Логика продублирована
// инлайн в анти-FOUC-скрипте index.html — держи их синхронными.

/** Ключ localStorage для режима темы ('system' | 'light' | 'dark'; отсутствие = system). */
export const THEME_KEY = 'spiritus-theme';

/** Ключ localStorage для размера текста ('compact' | 'normal' | 'large'; отсутствие = normal). */
export const FONT_SIZE_KEY = 'spiritus-font-size';

export const THEME_MODES = ['system', 'light', 'dark'];

/** Режимы темы → подписи в настройках. */
export const THEME_MODE_LABELS = {
  system: 'Системная',
  light: 'Светлая',
  dark: 'Тёмная',
};

/** Масштаб шрифта сообщений и списка чатов (CSS-переменная --font-scale). */
export const FONT_SIZES = {
  compact: 0.9,
  normal: 1,
  large: 1.1,
};

/** Варианты размера текста → подписи в настройках. */
export const FONT_SIZE_LABELS = {
  compact: 'Компактный',
  normal: 'Обычный',
  large: 'Крупный',
};

export const DEFAULT_FONT_SIZE = 'normal';

/** theme-color для светлой/тёмной темы (совпадает с --bg палитры styles.css). */
export const THEME_COLOR_LIGHT = '#f4f4f9';
export const THEME_COLOR_DARK = '#15161c';

/**
 * Нормализация режима темы из localStorage/настроек: 'light'/'dark' остаются как есть,
 * всё остальное (включая старый некорректный мусор и отсутствие ключа) → 'system'.
 * Старое значение 'dark' от редизайна #602 продолжает работать.
 */
export function normalizeThemeMode(raw) {
  return raw === 'light' || raw === 'dark' ? raw : 'system';
}

/**
 * Итоговая тема ('light' | 'dark') по режиму и системному prefers-color-scheme.
 * [prefersDark] учитывается только в режиме 'system'.
 */
export function resolveTheme(mode, prefersDark) {
  if (mode === 'light') return 'light';
  if (mode === 'dark') return 'dark';
  return prefersDark ? 'dark' : 'light';
}

/** theme-color мета по итоговой теме. */
export function themeColorFor(theme) {
  return theme === 'dark' ? THEME_COLOR_DARK : THEME_COLOR_LIGHT;
}

/** Нормализация размера текста: неизвестное/отсутствующее → 'normal'. */
export function normalizeFontSize(raw) {
  return Object.prototype.hasOwnProperty.call(FONT_SIZES, raw) ? raw : DEFAULT_FONT_SIZE;
}

/** Числовой масштаб шрифта (0.9/1/1.1) по значению из localStorage. */
export function fontScaleOf(raw) {
  return FONT_SIZES[normalizeFontSize(raw)];
}

function getStorage() {
  try {
    return typeof localStorage !== 'undefined' ? localStorage : null;
  } catch {
    return null; // приватный режим / доступ к storage запрещён
  }
}

/** Сохранённый режим темы ('system' по умолчанию). */
export function readThemeMode() {
  try {
    return normalizeThemeMode(getStorage()?.getItem(THEME_KEY));
  } catch {
    return 'system';
  }
}

/** Сохранить режим темы (молча игнорирует отказ localStorage). */
export function writeThemeMode(mode) {
  try {
    getStorage()?.setItem(THEME_KEY, normalizeThemeMode(mode));
  } catch { /* приватный режим */ }
}

/** Сохранённый размер текста ('normal' по умолчанию). */
export function readFontSize() {
  try {
    return normalizeFontSize(getStorage()?.getItem(FONT_SIZE_KEY));
  } catch {
    return DEFAULT_FONT_SIZE;
  }
}

/** Сохранить размер текста (молча игнорирует отказ localStorage). */
export function writeFontSize(size) {
  try {
    getStorage()?.setItem(FONT_SIZE_KEY, normalizeFontSize(size));
  } catch { /* приватный режим */ }
}