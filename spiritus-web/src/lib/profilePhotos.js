// #547: чистая логика истории фото профиля и приватности фото (#331/#332).

export const MAX_EXCEPTIONS = 500;

/** Индекс слайда по кругу: dir = +1/-1. */
export function stepIndex(index, dir, length) {
  if (!length) return 0;
  return (((index + dir) % length) + length) % length;
}

/** После удаления фото индекс не должен выйти за пределы. */
export function clampIndex(index, length) {
  if (!length) return 0;
  return Math.min(Math.max(index, 0), length - 1);
}

/** Добавить/убрать id из списка (без дублей). */
export function toggleId(list, id) {
  const arr = list || [];
  return arr.includes(id) ? arr.filter((x) => x !== id) : [...arr, id];
}

/**
 * Тело PUT privacy/avatar: при EVERYBODY действуют deny*, при NOBODY — allow*;
 * неактивные списки обнуляем, лимит ≤ 500 исключений.
 */
export function buildPrivacyBody(p) {
  const everybody = p.visibility !== 'NOBODY';
  const cut = (a) => (a || []).slice(0, MAX_EXCEPTIONS);
  return {
    visibility: everybody ? 'EVERYBODY' : 'NOBODY',
    allowUserIds: everybody ? [] : cut(p.allowUserIds),
    denyUserIds: everybody ? cut(p.denyUserIds) : [],
    allowChatIds: everybody ? [] : cut(p.allowChatIds),
    denyChatIds: everybody ? cut(p.denyChatIds) : [],
  };
}

/** Люди из личных/групповых чатов (кроме меня), без дублей, по имени. */
export function peopleFromChats(chats, meId) {
  const map = new Map();
  for (const c of chats || []) {
    for (const p of c.participants || []) {
      if (p.userId === meId || map.has(p.userId)) continue;
      map.set(p.userId, { id: p.userId, name: p.displayName || p.username || p.userId });
    }
  }
  return [...map.values()].sort((a, b) => a.name.localeCompare(b.name, 'ru'));
}
