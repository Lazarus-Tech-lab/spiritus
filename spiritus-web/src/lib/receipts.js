/**
 * #632: галочки отправлено/прочитано в вебе. Логика повторяет Android:
 * MessageView.kt (в пузыре — две галочки при readCount > 0) и
 * ChatListTicks.kt (в списке — две, когда isReadByAll).
 *
 * readByMe у своего сообщения всегда true (бэк считает его прочитанным автором),
 * поэтому само по себе оно галочки «прочитано» не даёт — смотрим на остальных.
 */
export const TICK_SENT = 'sent';
export const TICK_READ = 'read';

function isOutgoing(message, selfId, chatType) {
  if (!message || message.deleted || !selfId || message.senderId !== selfId) return false;
  // В каналах галочек нет (там просмотры), в «Избранном» — тоже, как в Android.
  return chatType !== 'SELF' && chatType !== 'CHANNEL';
}

/** Галочки в пузыре исходящего сообщения: null | 'sent' | 'read'. */
export function bubbleTicks(message, selfId, chatType) {
  if (!isOutgoing(message, selfId, chatType)) return null;
  return message.readCount > 0 || message.isReadByAll === true ? TICK_READ : TICK_SENT;
}

function allOthersRead(message, participants) {
  const created = Date.parse(message?.createdAt);
  if (!Number.isFinite(created)) return false;
  const others = (participants || []).filter((p) => p?.userId && p.userId !== message.senderId);
  // В личном чате непрочитавший собеседник — это и есть отсутствие второй галочки.
  return others.length > 0 && others.every((p) => {
    const readAt = Date.parse(p.lastReadAt);
    return Number.isFinite(readAt) && readAt >= created;
  });
}

/**
 * Галочки у последнего исходящего сообщения в списке чатов.
 * isReadByAll приходит от бэка; lastReadAt участников — запасной путь для старых ответов.
 */
export function chatListTicks(message, selfId, chatType, participants) {
  if (!isOutgoing(message, selfId, chatType)) return null;
  const read = typeof message.isReadByAll === 'boolean'
    ? message.isReadByAll
    : allOthersRead(message, participants);
  return read ? TICK_READ : TICK_SENT;
}
