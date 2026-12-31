// #631: чистая логика медиа-сообщений (стикеры, «Медиа +N», сетка миниатюр).
// Референсы: Android ui/chat/MessageView.kt, ui/chats/ChatPreview.kt.

export const MAX_GRID_PHOTOS = 4;

export function isStickerAttachment(attachment) {
  return attachment?.kind === 'STICKER';
}

/** Стикер приходит и как поле сообщения (снапшот), и как вложение kind=STICKER. */
export function hasSticker(message) {
  return !!message?.stickerId || (message?.attachments || []).some(isStickerAttachment);
}

export function isImageAttachment(attachment) {
  return Boolean(
    attachment &&
    attachment.kind !== 'DOCUMENT' &&
    !isStickerAttachment(attachment) &&
    String(attachment.contentType || '').startsWith('image/'),
  );
}

/** «Голый» стикер: без текста, без пузыря, без имени файла и кнопки скачивания. */
export function isBareSticker(message, { channelPost = false } = {}) {
  return Boolean(
    message &&
    !message.deleted &&
    !message.nonce &&
    !channelPost &&
    !(message.body || '').trim() &&
    hasSticker(message),
  );
}

/**
 * Превью сообщения с вложениями: при 2+ — компактная подпись со счётчиком «Медиа +N»
 * вместо имени только первого файла. Для одного вложения — [singleLabel].
 */
export function attachmentsPreviewText(attachments, singleLabel) {
  const list = Array.isArray(attachments) ? attachments : [];
  if (!list.length) return '';
  if (list.length === 1) return typeof singleLabel === 'function' ? singleLabel(list[0]) : '';
  const suffix = `+${list.length - 1}`;
  return list.some(isStickerAttachment) ? `Стикер ${suffix}` : `Медиа ${suffix}`;
}

/**
 * Ограничивает сетку миниатюр [max] плитками, чтобы много фото не раздували сообщение.
 * Остальные ([extra]) открываются из лайтбокса (по клику на «+N» и стрелкам).
 * #645: в сетку идёт и одиночное фото — одна плитка без имени файла и кнопок,
 * как у группы; раньше одно фото выпадало в обычный чип с именем и скачиванием.
 */
export function imageGridItems(attachments, max = MAX_GRID_PHOTOS) {
  const photos = (Array.isArray(attachments) ? attachments : []).filter(isImageAttachment);
  if (!photos.length) return { shown: [], extra: [], hidden: 0 };
  return {
    shown: photos.slice(0, max),
    extra: photos.slice(max),
    hidden: Math.max(0, photos.length - max),
  };
}
