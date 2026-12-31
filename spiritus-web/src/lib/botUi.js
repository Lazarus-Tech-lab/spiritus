// #693: значки ботов и «присутствие» ботов/служебных.

export function isBotUser(u) { return !!u && (u.kind === 'BOT' || u.isBot === true); }
export function isSystemUser(u) { return !!u && (u.kind === 'SYSTEM' || u.isSystem === true); }

/** Подпись вместо «был в сети»: «бот» / «служебный» или '' для обычного пользователя. */
export function botPresence(u) {
  if (isSystemUser(u)) return 'служебный';
  if (isBotUser(u)) return 'бот';
  return '';
}
