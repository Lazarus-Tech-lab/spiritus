// #544: обои чатов — описание фона (spec) в том же формате, что на Android
// (порт spiritus-android/.../core/ChatBackgroundSpec.kt, #318).
// Чистые функции без DOM — тестируются через node --test (как theme.js/folders.js).
//
// spec — JSON-объект (хранится строкой на сервере, PUT /api/users/me/backgrounds/{target}):
//   { type: "color"|"gradient"|"image", color: "#AARRGGBB", color2: string|null,
//     angle: number, attachmentId: string|null, blur: 0..1, dim: 0..1, fixed: boolean }
// Сервер формат не разбирает: только JSON-объект ≤2000 символов с известным type
// (ChatBackgroundService.validate), поэтому валидацию делает клиент.

export const TYPE_COLOR = 'color';
export const TYPE_GRADIENT = 'gradient';
export const TYPE_IMAGE = 'image';

/** Цвет по умолчанию — совпадает с Android (ChatBackgroundSpec.color). */
export const DEFAULT_COLOR = '#FFDDE3EC';

/** Угол градиента по умолчанию (Android: angle = 90). */
export const DEFAULT_ANGLE = 90;

/** Максимум размытия картинки в пикселях при blur = 1 (умножается на 0..1 из spec). */
export const MAX_BLUR_PX = 20;

/** Палитра сплошных цветов — как PRESET_COLORS на Android (светлые, потом тёмные). */
export const PRESET_COLORS = [
  '#FFDDE3EC', '#FFE8DFD3', '#FFD9EAD7', '#FFD7E4F0', '#FFEBD9E8', '#FFF3E7C9',
  '#FF1E2530', '#FF2B2233', '#FF1F2E27', '#FF16263A', '#FF33261F', '#FF0E1116',
];

/** Пресеты градиентов (пары цветов) — как PRESET_GRADIENTS на Android. */
export const PRESET_GRADIENTS = [
  ['#FF8EC5FC', '#FFE0C3FC'],
  ['#FFF6D365', '#FFFDA085'],
  ['#FF84FAB0', '#FF8FD3F4'],
  ['#FFA1C4FD', '#FFC2E9FB'],
  ['#FFFBC2EB', '#FFA6C1EE'],
  ['#FF667EEA', '#FF764BA2'],
  ['#FF0F2027', '#FF2C5364'],
  ['#FF232526', '#FF414345'],
];

/**
 * Разобрать «#AARRGGBB» (или «#RRGGBB» — альфа = FF) в компоненты 0..255 / 0..1.
 * как parseColor на Android: мусор → null.
 */
export function parseColorHex(s) {
  const h = String(s || '').replace(/^#/, '').trim();
  let r;
  let g;
  let b;
  let a = 255;
  if (/^[0-9a-fA-F]{6}$/.test(h)) {
    r = parseInt(h.slice(0, 2), 16);
    g = parseInt(h.slice(2, 4), 16);
    b = parseInt(h.slice(4, 6), 16);
  } else if (/^[0-9a-fA-F]{8}$/.test(h)) {
    a = parseInt(h.slice(0, 2), 16);
    r = parseInt(h.slice(2, 4), 16);
    g = parseInt(h.slice(4, 6), 16);
    b = parseInt(h.slice(6, 8), 16);
  } else {
    return null;
  }
  return { r, g, b, a: a / 255 };
}

/** «#AARRGGBB» → CSS rgba(...); некорректный цвет → дефолтный #FFDDE3EC (как Android). */
export function hexToCss(s) {
  const c = parseColorHex(s) || parseColorHex(DEFAULT_COLOR);
  return `rgba(${c.r}, ${c.g}, ${c.b}, ${round3(c.a)})`;
}

function round3(x) {
  return Math.round(x * 1000) / 1000;
}

function clamp01(x) {
  const n = Number(x);
  if (!Number.isFinite(n)) return 0;
  return Math.min(1, Math.max(0, n));
}

/** blur/dim из spec (0..1) → пиксели размытия (максимум MAX_BLUR_PX). */
export function blurPx(blur) {
  return Math.round(clamp01(blur) * MAX_BLUR_PX);
}

/**
 * Разобрать spec из строки JSON или готового объекта в нормализованный вид
 * с дефолтами Android. Невалидный/неизвестный type (у image без attachmentId) → null.
 * @returns {{type: string, color: string, color2: string|null, angle: number,
 *   attachmentId: string|null, blur: number, dim: number, fixed: boolean}|null}
 */
export function parseBackgroundSpec(raw) {
  let obj = raw;
  if (typeof raw === 'string') {
    const t = raw.trim();
    if (!t.startsWith('{') || !t.endsWith('}')) return null;
    try {
      obj = JSON.parse(t);
    } catch {
      return null;
    }
  }
  if (!obj || typeof obj !== 'object' || Array.isArray(obj)) return null;
  const type = [TYPE_COLOR, TYPE_GRADIENT, TYPE_IMAGE].includes(obj.type) ? obj.type : null;
  if (!type) return null;
  const attachmentId = typeof obj.attachmentId === 'string' && obj.attachmentId.trim() ? obj.attachmentId.trim() : null;
  if (type === TYPE_IMAGE && !attachmentId) return null;
  const angleRaw = Number(obj.angle);
  return {
    type,
    color: typeof obj.color === 'string' && obj.color.trim() ? obj.color.trim() : DEFAULT_COLOR,
    color2: typeof obj.color2 === 'string' && obj.color2.trim() ? obj.color2.trim() : null,
    angle: Number.isFinite(angleRaw) ? Math.round(angleRaw) : DEFAULT_ANGLE,
    attachmentId,
    blur: clamp01(obj.blur),
    dim: clamp01(obj.dim),
    fixed: Boolean(obj.fixed),
  };
}

/** Собрать spec обратно в JSON-строку для PUT /api/users/me/backgrounds/{target}. */
export function specToString(spec) {
  return JSON.stringify(spec);
}

/** CSS градиента для gradient-фона (color2 по умолчанию = color, как Android color2Int). */
export function gradientCss(spec) {
  const from = hexToCss(spec.color);
  const to = spec.color2 ? hexToCss(spec.color2) : from;
  return `linear-gradient(${spec.angle}deg, ${from}, ${to})`;
}

/**
 * Приоритет фонов открытого чата: свой личный (по chatId) → админский
 * (фон чата от OWNER/ADMIN, если участник его не скрыл) → глобальный личный
 * (chatId = null). Возвращает нормализованный spec или null (никакого фона).
 */
export function resolveChatBackground({ personalSpec, adminSpec, adminHidden = false, globalSpec } = {}) {
  const personal = parseBackgroundSpec(personalSpec);
  if (personal) return personal;
  if (!adminHidden) {
    const admin = parseBackgroundSpec(adminSpec);
    if (admin) return admin;
  }
  return parseBackgroundSpec(globalSpec);
}

/**
 * CSS-стиль для области сообщений (.messages-scroll) поResolved spec.
 * [imageUrl] — objectURL картинки для type = image (загружается отдельно, с токеном);
 * пока картинка не загружена, для image возвращается null (фон не трогаем).
 * @returns {object|null} стиль или null
 */
export function backgroundStyle(spec, imageUrl = null) {
  if (!spec) return null;
  if (spec.type === TYPE_IMAGE) {
    if (!imageUrl) return null;
    return {
      backgroundImage: `url("${imageUrl}")`,
      backgroundSize: 'cover',
      backgroundPosition: 'center',
      backgroundRepeat: 'no-repeat',
    };
  }
  if (spec.type === TYPE_GRADIENT) {
    return { backgroundImage: gradientCss(spec) };
  }
  return { backgroundColor: hexToCss(spec.color) };
}