// node --test src/lib/ — свои имя/фото контакта (#548).
import test from 'node:test';
import assert from 'node:assert/strict';

import { applyOverride, applyOverridesToChat, overridesMap } from './contactOverrides.js';

test('overridesMap: пустые записи пропускаются', () => {
  const m = overridesMap([{ userId: 'a', displayName: 'Вася' }, { userId: 'b' }, null]);
  assert.deepEqual(Object.keys(m), ['a']);
});

test('applyOverride: накладывает имя и фото, пустое не трогает', () => {
  const p = { displayName: 'Orig', avatarUrl: '/o.png', updatedAt: '1' };
  assert.deepEqual(applyOverride(p, { displayName: 'Мой' }), { displayName: 'Мой', avatarUrl: '/o.png', updatedAt: '1' });
  assert.deepEqual(applyOverride(p, { avatarUrl: '/m.png', updatedAt: '2' }), { displayName: 'Orig', avatarUrl: '/m.png', updatedAt: '2' });
  assert.equal(applyOverride(p, undefined), p);
});

test('applyOverridesToChat: меняет только собеседника в личном чате', () => {
  const chat = { type: 'DIRECT', participants: [{ userId: 'me', displayName: 'Я' }, { userId: 'u', displayName: 'Orig' }] };
  const res = applyOverridesToChat(chat, { u: { displayName: 'Мой' }, me: { displayName: 'X' } }, 'me');
  assert.deepEqual(res.participants.map((p) => p.displayName), ['Я', 'Мой']);
  const group = { type: 'GROUP', participants: chat.participants };
  assert.equal(applyOverridesToChat(group, { u: { displayName: 'Мой' } }, 'me'), group);
});

test('applyOverridesToChat: SECRET тоже; без override — тот же объект', () => {
  const secret = { type: 'SECRET', participants: [{ userId: 'me' }, { userId: 'u', displayName: 'Orig' }] };
  assert.equal(applyOverridesToChat(secret, { u: { displayName: 'Мой' } }, 'me').participants[1].displayName, 'Мой');
  assert.equal(applyOverridesToChat(secret, { x: { displayName: 'Мой' } }, 'me'), secret);
});
