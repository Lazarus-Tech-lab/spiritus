// Версия сборки веба и отправка её на сервер (#697): нужна бэку для заметок «Что нового».
// Сервер сам считает для web новейшую версию каталога и идемпотентен, поэтому дедуп по версии
// не нужен: шлём раз за загрузку страницы на пользователя и не чаще раза в сутки.
export const APP_VERSION_KEY_PREFIX = 'spiritus.reportedAppVersionAt.';
export const REPORT_INTERVAL_MS = 24 * 60 * 60 * 1000;

export function appVersionKey(userId) {
  return APP_VERSION_KEY_PREFIX + userId;
}

/** Версия сборки (vite define из package.json); вне сборки (тесты) — пусто. */
export function currentAppVersion() {
  // eslint-disable-next-line no-undef
  return typeof __APP_VERSION__ !== 'undefined' ? String(__APP_VERSION__) : '';
}

/**
 * Отправляет версию, если для userId не было успешного отчёта за последние 24 ч.
 * Время сохраняется только при успехе, ошибки глотаются. Возвращает true, если отправка прошла.
 */
export async function reportVersionIfChanged({ version, userId, storage, send, now = Date.now() }) {
  if (!version || !userId) return false;
  const key = appVersionKey(userId);
  try {
    const last = Number(storage?.getItem(key));
    if (last && now - last >= 0 && now - last < REPORT_INTERVAL_MS) return false;
  } catch {
    // storage недоступен — отправим
  }
  try {
    await send(version);
  } catch {
    return false;
  }
  try {
    storage?.setItem(key, String(now));
  } catch {
    // не критично
  }
  return true;
}
