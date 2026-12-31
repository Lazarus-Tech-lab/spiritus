// #633: оформление чата в списке и шапке — «Избранное» и аватары бесед/каналов.
// Чистые функции без React/DOM: переиспользуются App.jsx и покрываются тестами.

export const SAVED_CHAT_TITLE = 'Избранное';

export function isSavedChat(chat) {
  return Boolean(chat) && chat.type === 'SELF';
}

/** GROUP/CHANNEL: аватарка чата (публичный /api/public/chats/{id}/avatar) с версией для кэша. */
export function channelAvatar(chat) {
  if (!chat || !chat.avatarUrl || (chat.type !== 'GROUP' && chat.type !== 'CHANNEL')) return null;
  return { id: chat.id, avatarUrl: chat.avatarUrl, updatedAt: chat.updatedAt || null };
}

/**
 * Заголовок, не зависящий от участников. Для личных чатов возвращает null —
 * там имя берётся из профиля собеседника (participant → кэш профилей).
 */
export function displayChatTitle(chat) {
  if (!chat) return 'Чат';
  if (isSavedChat(chat)) return SAVED_CHAT_TITLE;
  if (chat.type === 'GROUP') return chat.title || 'Беседа';
  if (chat.type === 'CHANNEL') return chat.title || 'Канал';
  return null;
}
