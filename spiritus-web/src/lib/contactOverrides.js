// #548: свои имя и фото контакта («для меня»). Бэк (#333) отдаёт список override'ов
// GET /api/users/me/contact-overrides -> [{ userId, displayName, avatarUrl, updatedAt }].

/** Список override'ов -> карта по userId. */
export function overridesMap(list) {
  const map = {};
  for (const o of list || []) {
    if (o?.userId && (o.displayName || o.avatarUrl)) map[o.userId] = o;
  }
  return map;
}

/** Профиль/участник с наложенным override (пустые поля override оригинал не трогают). */
export function applyOverride(profile, override) {
  if (!profile || !override) return profile;
  const next = { ...profile };
  if (override.displayName) next.displayName = override.displayName;
  if (override.avatarUrl) {
    next.avatarUrl = override.avatarUrl;
    next.updatedAt = override.updatedAt || next.updatedAt;
  }
  return next;
}

/** Чаты с наложением override на второго участника личных чатов (DIRECT/SECRET). */
export function applyOverridesToChat(chat, overrides, meId) {
  if (!chat || !overrides || !Object.keys(overrides).length) return chat;
  if (chat.type !== 'DIRECT' && chat.type !== 'SECRET') return chat;
  let changed = false;
  const participants = (chat.participants || []).map((p) => {
    if (p.userId === meId || !overrides[p.userId]) return p;
    changed = true;
    return { ...applyOverride(p, overrides[p.userId]), userId: p.userId };
  });
  return changed ? { ...chat, participants } : chat;
}
