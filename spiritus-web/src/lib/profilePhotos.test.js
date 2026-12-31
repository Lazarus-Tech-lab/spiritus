// node --test src/lib/ — история фото и приватность фото (#547).
import test from 'node:test';
import assert from 'node:assert/strict';

import { stepIndex, clampIndex, toggleId, buildPrivacyBody, peopleFromChats } from './profilePhotos.js';

test('stepIndex листает по кругу', () => {
  assert.equal(stepIndex(0, -1, 3), 2);
  assert.equal(stepIndex(2, 1, 3), 0);
  assert.equal(stepIndex(0, 1, 0), 0);
});

test('clampIndex', () => {
  assert.equal(clampIndex(5, 3), 2);
  assert.equal(clampIndex(1, 0), 0);
});

test('toggleId', () => {
  assert.deepEqual(toggleId(['a'], 'b'), ['a', 'b']);
  assert.deepEqual(toggleId(['a', 'b'], 'a'), ['b']);
  assert.deepEqual(toggleId(undefined, 'a'), ['a']);
});

test('buildPrivacyBody: EVERYBODY — только deny, NOBODY — только allow', () => {
  const p = { visibility: 'EVERYBODY', allowUserIds: ['a'], denyUserIds: ['d'], allowChatIds: ['c'], denyChatIds: ['x'] };
  assert.deepEqual(buildPrivacyBody(p), { visibility: 'EVERYBODY', allowUserIds: [], denyUserIds: ['d'], allowChatIds: [], denyChatIds: ['x'] });
  assert.deepEqual(buildPrivacyBody({ ...p, visibility: 'NOBODY' }), { visibility: 'NOBODY', allowUserIds: ['a'], denyUserIds: [], allowChatIds: ['c'], denyChatIds: [] });
});

test('peopleFromChats исключает меня и дубли', () => {
  const chats = [
    { participants: [{ userId: 'me' }, { userId: 'u2', displayName: 'Борис' }] },
    { participants: [{ userId: 'u2', displayName: 'Борис' }, { userId: 'u3', username: 'anna' }] },
  ];
  assert.deepEqual(peopleFromChats(chats, 'me').map((x) => x.id).sort(), ['u2', 'u3']);
});
