// node --test src/lib/ — #549
import { test } from 'node:test';
import assert from 'node:assert/strict';
import { parseJoinToken, joinErrorText, joinLabels, rememberPendingJoin, readPendingJoin, clearPendingJoin } from './joinLink.js';

test('токен из /join/<токен>', () => {
  assert.equal(parseJoinToken('/join/AbC_d-1234567890xyz'), 'AbC_d-1234567890xyz');
  assert.equal(parseJoinToken('/join/AbC_d-1234567890xyz/'), 'AbC_d-1234567890xyz');
});

test('не join-пути → null', () => {
  assert.equal(parseJoinToken('/'), null);
  assert.equal(parseJoinToken('/join/'), null);
  assert.equal(parseJoinToken('/join/a/b'), null);
  assert.equal(parseJoinToken('/invite'), null);
  assert.equal(parseJoinToken(null), null);
});

test('тексты ошибок по статусу', () => {
  assert.match(joinErrorText({ status: 404 }), /недействительна/);
  assert.match(joinErrorText({ status: 410 }), /истёк/);
  assert.match(joinErrorText({ status: 410, message: 'invite link is expired' }), /Срок действия/);
  assert.match(joinErrorText({ status: 410, message: 'invite link is exhausted' }), /Лимит/);
  assert.match(joinErrorText({ status: 410, message: 'invite link is revoked' }), /отозвана/);
  assert.match(joinErrorText({ status: 400, message: 'bad' }), /нельзя вступить/);
  assert.equal(joinErrorText({ status: 500, message: 'boom' }), 'boom');
  assert.ok(joinErrorText(null).length > 0);
});

test('подписи по типу', () => {
  assert.equal(joinLabels('CHANNEL').action, 'Подписаться');
  assert.equal(joinLabels('GROUP').action, 'Вступить');
});

test('pending join сохраняется и очищается', () => {
  const m = new Map();
  const st = { getItem: (k) => m.get(k) ?? null, setItem: (k, v) => m.set(k, v), removeItem: (k) => m.delete(k) };
  assert.equal(readPendingJoin(st), null);
  rememberPendingJoin('tok12345', st);
  assert.equal(readPendingJoin(st), 'tok12345');
  clearPendingJoin(st);
  assert.equal(readPendingJoin(st), null);
});
