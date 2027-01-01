// Версия сборки веба и отправка её на сервер (#697): нужна бэку для заметок «Что нового».
export const APP_VERSION_KEY = 'spiritus.reportedAppVersion';

/** Версия сборки (vite define из package.json); вне сборки (тесты) — пусто. */
export function currentAppVersion() {
  // eslint-disable-next-line no-undef
  return typeof __APP_VERSION__ !== 'undefined' ? String(__APP_VERSION__) : '';
}

/**
 * Отправляет версию, если она отличается от сохранённой. Сохраняет только при успехе,
 * ошибки глотает (не ломают приложение). Возвращает true, если отправка прошла.
 */
export async function reportVersionIfChanged({ version, storage, send }) {
  if (!version) return false;
  try {
    if (storage?.getItem(APP_VERSION_KEY) === version) return false;
  } catch {
    // storage недоступен — отправим
  }
  try {
    await send(version);
  } catch {
    return false;
  }
  try {
    storage?.setItem(APP_VERSION_KEY, version);
  } catch {
    // не критично
  }
  return true;
}
