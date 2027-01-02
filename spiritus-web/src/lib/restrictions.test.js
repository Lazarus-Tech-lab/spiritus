// node --test src/lib/ — ограничения участника (#752).
import test from 'node:test';
import assert from 'node:assert/strict';
import { activeRestrictions, can, participantLabel, reasonFor } from './restrictions.js';

const full = { canSendMessages: true, canSendMedia: true, canSendPolls: true, canSendOther: true, untilDate: null };
const now = Date.parse('2027-01-02T12:00:00Z');

test('null и полный набор прав — ограничений нет', () => {
  assert.equal(activeRestrictions(null, now), null);
  assert.equal(activeRestrictions(full, now), null);
  assert.equal(participantLabel(null, now), null);
  assert.equal(reasonFor(null, 'media', now), null);
});

test('истёкший срок снимает ограничение', () => {
  const r = { ...full, canSendMedia: false, untilDate: '2027-01-01T00:00:00Z' };
  assert.equal(can(r, 'media', now), true);
  assert.equal(participantLabel(r, now), null);
});

test('запрет писать закрывает все виды', () => {
  const r = { ...full, canSendMessages: false };
  for (const k of ['messages', 'media', 'polls', 'other']) assert.equal(can(r, k, now), false);
  assert.match(reasonFor(r, 'messages', now), /писать/);
});

test('запрет только медиа', () => {
  const r = { ...full, canSendMedia: false, untilDate: '2027-02-01T00:00:00Z' };
  assert.equal(can(r, 'messages', now), true);
  assert.equal(can(r, 'media', now), false);
  assert.equal(can(r, 'polls', now), true);
  assert.match(reasonFor(r, 'media', now), /медиа.* до /);
  assert.match(participantLabel(r, now), /^Ограничен \(до /);
});

test('бессрочное — без «до»', () => {
  const r = { ...full, canSendOther: false };
  assert.equal(participantLabel(r, now), 'Ограничен');
  assert.equal(reasonFor(r, 'other', now), 'Отправка стикеров и GIF запрещена');
});
