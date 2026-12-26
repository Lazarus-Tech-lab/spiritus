import test from 'node:test';
import assert from 'node:assert/strict';
import { bubbleTicks, chatListTicks, TICK_READ, TICK_SENT } from './receipts.js';

const me = 'u-me';
const other = 'u-other';
const base = {
  id: 'm1',
  senderId: me,
  createdAt: '2026-12-26T10:00:00Z',
  deleted: false,
  readByMe: true,
  readCount: 0,
  isReadByAll: false,
};

test('bubbleTicks: своё сообщение без прочтений — одна галочка', () => {
  assert.equal(bubbleTicks(base, me, 'DIRECT'), TICK_SENT);
  assert.equal(bubbleTicks({ ...base, readByMe: false }, me, 'DIRECT'), TICK_SENT);
});

test('bubbleTicks: readCount > 0 или isReadByAll — две галочки (как в Android)', () => {
  assert.equal(bubbleTicks({ ...base, readCount: 1 }, me, 'GROUP'), TICK_READ);
  assert.equal(bubbleTicks({ ...base, isReadByAll: true }, me, 'DIRECT'), TICK_READ);
});

test('bubbleTicks: галочек нет у чужих, удалённых, в SELF и CHANNEL', () => {
  assert.equal(bubbleTicks({ ...base, senderId: other, readCount: 1 }, me, 'DIRECT'), null);
  assert.equal(bubbleTicks({ ...base, deleted: true, readCount: 1 }, me, 'DIRECT'), null);
  assert.equal(bubbleTicks({ ...base, readCount: 1 }, me, 'SELF'), null);
  assert.equal(bubbleTicks({ ...base, readCount: 1 }, me, 'CHANNEL'), null);
  assert.equal(bubbleTicks(null, me, 'DIRECT'), null);
});

test('chatListTicks: две галочки только когда прочитали все', () => {
  assert.equal(chatListTicks(base, me, 'DIRECT', []), TICK_SENT);
  assert.equal(chatListTicks({ ...base, readCount: 1 }, me, 'GROUP', []), TICK_SENT);
  assert.equal(chatListTicks({ ...base, isReadByAll: true }, me, 'GROUP', []), TICK_READ);
  assert.equal(chatListTicks({ ...base, senderId: other, isReadByAll: true }, me, 'GROUP', []), null);
  assert.equal(chatListTicks(null, me, 'DIRECT', []), null);
  assert.equal(chatListTicks({ ...base, isReadByAll: true }, me, 'CHANNEL', []), null);
});

test('chatListTicks: запасной расчёт по lastReadAt участников', () => {
  const msg = { ...base, isReadByAll: undefined };
  const participants = [{ userId: other, lastReadAt: '2026-12-26T10:01:00Z' }];
  const late = [{ userId: other, lastReadAt: '2026-12-26T09:59:00Z' }];
  assert.equal(chatListTicks(msg, me, 'DIRECT', participants), TICK_READ);
  assert.equal(chatListTicks(msg, me, 'DIRECT', late), TICK_SENT);
  assert.equal(chatListTicks(msg, me, 'DIRECT', []), TICK_SENT);
});
