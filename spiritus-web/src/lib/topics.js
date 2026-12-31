// Чистая логика тем форума (#578). Контракт — spiritus.md (#424).

/** Роль OWNER/ADMIN. */
export function isModeratorRole(role) {
  return role === 'OWNER' || role === 'ADMIN';
}

/** Править/закрывать/удалять тему: не General; автор темы или OWNER/ADMIN. */
export function canManageTopic(topic, role, meId) {
  if (!topic || topic.general) return false;
  return isModeratorRole(role) || (!!meId && topic.createdBy === meId);
}

/** Писать в тему: закрытая — только автор темы и OWNER/ADMIN. */
export function canPostInTopic(topic, role, meId) {
  if (!topic) return false;
  if (!topic.closed) return true;
  return isModeratorRole(role) || (!!meId && topic.createdBy === meId);
}

/** topicId для POST messages: для General не шлём. */
export function topicIdForSend(topic) {
  return topic && !topic.general ? topic.id : undefined;
}

/** Query-строка GET messages: для General тоже передаём его id (сервер вернёт сообщения без темы). */
export function topicQuery(topic) {
  return topic ? `&topicId=${encodeURIComponent(topic.id)}` : '';
}

