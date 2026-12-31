// #549: страница /join/<токен> — вступление по ссылке-приглашению (#30).

const KEY = 'spiritus.pendingJoin';

/** Токен из pathname вида /join/<токен> (base64url) или null. */
export function parseJoinToken(pathname) {
  const m = /^\/join\/([A-Za-z0-9_-]{8,128})\/?$/.exec(pathname || '');
  return m ? m[1] : null;
}

/** Человеческий текст ошибки превью/вступления по HTTP-статусу. */
export function joinErrorText(err) {
  const status = err && err.status;
  if (status === 404) return 'Ссылка-приглашение недействительна: проверьте, что она скопирована полностью.';
  if (status === 410) {
    const m = String((err && err.message) || '').toLowerCase();
    if (m.includes('expired')) return 'Срок действия ссылки-приглашения истёк.';
    if (m.includes('exhausted')) return 'Лимит вступлений по этой ссылке исчерпан.';
    if (m.includes('revoked')) return 'Ссылка-приглашение отозвана владельцем.';
    return 'Ссылка-приглашение больше не работает: срок истёк, лимит исчерпан или ссылка отозвана.';
  }
  if (status === 400) return 'По этой ссылке нельзя вступить: она не ведёт в группу или канал.';
  if (status === 401) return 'Войдите в аккаунт, чтобы вступить по ссылке.';
  if (status === 403) return 'Вступление по этой ссылке недоступно.';
  return (err && err.message) || 'Не удалось открыть приглашение. Попробуйте позже.';
}

/** Заголовок/кнопка по типу чата. */
export function joinLabels(type) {
  return type === 'CHANNEL'
    ? { kind: 'Канал', action: 'Подписаться' }
    : { kind: 'Группа', action: 'Вступить' };
}

/** Токен переживает форму входа/регистрации (sessionStorage). */
export function rememberPendingJoin(token, storage = globalThis.sessionStorage) {
  try { storage?.setItem(KEY, token); } catch { /* приватный режим */ }
}
export function readPendingJoin(storage = globalThis.sessionStorage) {
  try { return storage?.getItem(KEY) || null; } catch { return null; }
}
export function clearPendingJoin(storage = globalThis.sessionStorage) {
  try { storage?.removeItem(KEY); } catch { /* ignore */ }
}
