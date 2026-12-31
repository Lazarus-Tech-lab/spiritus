// #550: раздел «Устройства» — подписи и порядок сессий.
// Бэк (#252): GET /api/auth/sessions → [{id, deviceName, userAgent, ipAddress, lastActivityAt, expiresAt, createdAt, current}],
// DELETE /api/auth/sessions/{id} → 204, POST /api/auth/logout-all → 204.

/** Название устройства: deviceName, иначе грубый разбор userAgent, иначе «Неизвестное устройство». */
export function sessionDeviceLabel(s) {
  const name = (s?.deviceName || '').trim();
  if (name) return name;
  const ua = s?.userAgent || '';
  if (!ua) return 'Неизвестное устройство';
  const browser = /Edg\//.test(ua) ? 'Edge' : /OPR\/|Opera/.test(ua) ? 'Opera' : /Firefox\//.test(ua) ? 'Firefox'
    : /Chrome\//.test(ua) ? 'Chrome' : /Safari\//.test(ua) ? 'Safari' : null;
  const os = /Android/.test(ua) ? 'Android' : /iPhone|iPad|iOS/.test(ua) ? 'iOS' : /Windows/.test(ua) ? 'Windows'
    : /Mac OS X|Macintosh/.test(ua) ? 'macOS' : /Linux/.test(ua) ? 'Linux' : null;
  return [browser, os].filter(Boolean).join(' · ') || ua.slice(0, 40);
}

/** Текущая сессия первой, остальные — по последней активности (свежие выше). */
export function sortSessions(list) {
  return [...(list || [])].sort((a, b) => {
    if (!!a.current !== !!b.current) return a.current ? -1 : 1;
    return new Date(b.lastActivityAt || 0) - new Date(a.lastActivityAt || 0);
  });
}
