// #752: ограничения участника (Bot API restrictChatMember). Чистая логика — как на Android.
// restrictions: null | {canSendMessages, canSendMedia, canSendPolls, canSendOther, untilDate}

/** Срок истёк (untilDate = null — бессрочно). Сервер всё равно перепроверит. */
export function isExpired(r, now = Date.now()) {
  if (!r || !r.untilDate) return false;
  const t = Date.parse(r.untilDate);
  return Number.isFinite(t) && t <= now;
}

/** Активные ограничения или null. */
export function activeRestrictions(r, now = Date.now()) {
  if (!r || isExpired(r, now)) return null;
  const full = r.canSendMessages && r.canSendMedia && r.canSendPolls && r.canSendOther;
  return full ? null : r;
}

/** Можно ли сейчас: kind = 'messages' | 'media' | 'polls' | 'other'. */
export function can(r, kind, now = Date.now()) {
  const a = activeRestrictions(r, now);
  if (!a) return true;
  if (!a.canSendMessages) return false; // запрет писать закрывает всё
  switch (kind) {
    case 'media': return !!a.canSendMedia;
    case 'polls': return !!a.canSendPolls;
    case 'other': return !!a.canSendOther;
    default: return true;
  }
}

function formatUntil(untilDate) {
  if (!untilDate) return '';
  const d = new Date(untilDate);
  if (Number.isNaN(d.getTime())) return '';
  return d.toLocaleString('ru-RU', { day: '2-digit', month: '2-digit', year: 'numeric', hour: '2-digit', minute: '2-digit' });
}

/** Подпись у участника: «Ограничен (до …)» / «Ограничен»; null — ограничений нет. */
export function participantLabel(r, now = Date.now()) {
  const a = activeRestrictions(r, now);
  if (!a) return null;
  const until = formatUntil(a.untilDate);
  return until ? `Ограничен (до ${until})` : 'Ограничен';
}

/** Причина для композера/тоста; null — действие разрешено. */
export function reasonFor(r, kind, now = Date.now()) {
  if (can(r, kind, now)) return null;
  const a = activeRestrictions(r, now);
  const until = formatUntil(a?.untilDate);
  const tail = until ? ` до ${until}` : '';
  if (!a.canSendMessages) return `Администратор запретил вам писать в этот чат${tail}`;
  switch (kind) {
    case 'media': return `Отправка медиа запрещена${tail}`;
    case 'polls': return `Создание опросов запрещено${tail}`;
    default: return `Отправка стикеров и GIF запрещена${tail}`;
  }
}
