import test from 'node:test';
import assert from 'node:assert/strict';
import {
  MAX_GRID_PHOTOS,
  attachmentsPreviewText,
  hasSticker,
  imageGridItems,
  isBareSticker,
  isImageAttachment,
  isStickerAttachment,
} from './mediaPreview.js';

const img = (id, kind = 'IMAGE') => ({ id, kind, contentType: 'image/jpeg', fileName: `${id}.jpg` });

test('стикер распознаётся по полю сообщения и по вложению', () => {
  assert.equal(hasSticker({ stickerId: 's1' }), true);
  assert.equal(hasSticker({ attachments: [{ id: 'a1', kind: 'STICKER' }] }), true);
  assert.equal(hasSticker({ attachments: [img('a1')] }), false);
  assert.equal(isStickerAttachment({ kind: 'STICKER' }), true);
  assert.equal(isImageAttachment({ kind: 'STICKER', contentType: 'image/webp' }), false);
  assert.equal(isImageAttachment({ kind: 'DOCUMENT', contentType: 'image/jpeg' }), false);
  assert.equal(isImageAttachment(img('a1')), true);
});

test('голый стикер — только без текста и не в посте канала', () => {
  assert.equal(isBareSticker({ stickerId: 's1', attachments: [{ kind: 'STICKER' }] }), true);
  assert.equal(isBareSticker({ stickerId: 's1', body: 'подпись' }), false);
  assert.equal(isBareSticker({ stickerId: 's1', deleted: true }), false);
  assert.equal(isBareSticker({ stickerId: 's1', nonce: 'шифротекст' }), false);
  assert.equal(isBareSticker({ stickerId: 's1' }, { channelPost: true }), false);
});

test('превью нескольких вложений — «Медиа +N» вместо имени первого файла', () => {
  const single = (a) => `Вложение: ${a.fileName}`;
  assert.equal(attachmentsPreviewText([img('a1')], single), 'Вложение: a1.jpg');
  assert.equal(attachmentsPreviewText([img('a1'), img('a2'), img('a3')], single), 'Медиа +2');
  assert.equal(attachmentsPreviewText([img('a1'), { kind: 'DOCUMENT', fileName: 'd.pdf' }], single), 'Медиа +1');
  assert.equal(
    attachmentsPreviewText([{ kind: 'STICKER' }, { kind: 'STICKER' }], single),
    'Стикер +1',
  );
  assert.equal(attachmentsPreviewText([], single), '');
});

test('сетка миниатюр ограничена и отдаёт скрытые изображения', () => {
  const photos = Array.from({ length: 7 }, (_, i) => img(`a${i}`));
  const grid = imageGridItems(photos);
  assert.equal(MAX_GRID_PHOTOS, 4);
  assert.equal(grid.shown.length, 4);
  assert.equal(grid.hidden, 3);
  assert.equal(grid.extra.length, 3);
  assert.deepEqual(grid.extra.map((a) => a.id), ['a4', 'a5', 'a6']);
  // #645: одиночное фото тоже идёт в сетку (одна плитка, без чипа с именем)
  const single = imageGridItems([img('a1')]);
  assert.equal(single.shown.length, 1);
  assert.equal(single.shown[0].id, 'a1');
  assert.equal(imageGridItems([]).shown.length, 0);
});
