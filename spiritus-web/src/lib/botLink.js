// #693: deep-link /bot/<username>?start=<payload>, spiritus://bot/<username>?start=…, https://host/bot/…

const KEY = 'spiritus.pendingBot';
const BOT_PATH = /^\/bot\/([A-Za-z0-9_]{3,64})\/?$/;

/** pathname+search вида /bot/<username>?start=<payload> -> {username, payload} | null. */
export function parseBotPath(pathname, search = '') {
  const m = BOT_PATH.exec(pathname || '');
  if (!m) return null;
  const payload = new URLSearchParams(search || '').get('start') || '';
  return { username: m[1], payload: payload.slice(0, 64) };
}

/** Ссылка (spiritus://bot/x?start=y или https://host/bot/x?start=y) -> {username,payload} | null. */
export function parseBotLink(href, host = '') {
  if (!href || typeof href !== 'string') return null;
  let u;
  try { u = new URL(href); } catch { return null; }
  if (u.protocol === 'spiritus:') {
    if (u.hostname !== 'bot') return null;
    return parseBotPath(`/bot${u.pathname}`, u.search);
  }
  if (u.protocol === 'https:' || u.protocol === 'http:') {
    if (host && u.host !== host) return null;
    return parseBotPath(u.pathname, u.search);
  }
  return null;
}

/** Первая bot-ссылка в тексте либо null. */
export function findBotLinkInText(text, host = '') {
  const re = /(?:spiritus|https?):\/\/[^\s<>"')]+/g;
  let m;
  while ((m = re.exec(text || ''))) {
    const r = parseBotLink(m[0], host);
    if (r) return r;
  }
  return null;
}

/** Текст для «Начать»: /start или /start <payload>. */
export function startText(payload) {
  return payload ? `/start ${payload}` : '/start';
}

export function rememberPendingBot(link, storage = globalThis.sessionStorage) {
  try { storage?.setItem(KEY, JSON.stringify(link)); } catch { /* приватный режим */ }
}
export function readPendingBot(storage = globalThis.sessionStorage) {
  try {
    const v = JSON.parse(storage?.getItem(KEY) || 'null');
    return v && typeof v.username === 'string' ? { username: v.username, payload: v.payload || '' } : null;
  } catch { return null; }
}
export function clearPendingBot(storage = globalThis.sessionStorage) {
  try { storage?.removeItem(KEY); } catch { /* ignore */ }
}
