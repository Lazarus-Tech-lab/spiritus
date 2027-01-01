import test from 'node:test';
import assert from 'node:assert/strict';
import { appVersionKey, reportVersionIfChanged, REPORT_INTERVAL_MS } from './appVersion.js';

function mem(initial = {}) {
  const m = { ...initial };
  return { getItem: (k) => (k in m ? m[k] : null), setItem: (k, v) => { m[k] = v; }, m };
}

const NOW = 1_800_000_000_000;

test('новый пользователь — отправляет и сохраняет время', async () => {
  const s = mem();
  const sent = [];
  const ok = await reportVersionIfChanged({ version: '1.2.0', userId: 'u1', storage: s, now: NOW, send: async (v) => sent.push(v) });
  assert.equal(ok, true);
  assert.deepEqual(sent, ['1.2.0']);
  assert.equal(s.m[appVersionKey('u1')], String(NOW));
});

test('тот же пользователь < 24 ч — не отправляет', async () => {
  const s = mem({ [appVersionKey('u1')]: String(NOW - REPORT_INTERVAL_MS + 1000) });
  let called = false;
  const ok = await reportVersionIfChanged({ version: '1.2.0', userId: 'u1', storage: s, now: NOW, send: async () => { called = true; } });
  assert.equal(ok, false);
  assert.equal(called, false);
});

test('>= 24 ч — отправляет снова', async () => {
  const s = mem({ [appVersionKey('u1')]: String(NOW - REPORT_INTERVAL_MS) });
  let called = false;
  const ok = await reportVersionIfChanged({ version: '1.2.0', userId: 'u1', storage: s, now: NOW, send: async () => { called = true; } });
  assert.equal(ok, true);
  assert.equal(called, true);
  assert.equal(s.m[appVersionKey('u1')], String(NOW));
});

test('другой пользователь в том же браузере — отправляет', async () => {
  const s = mem({ [appVersionKey('u1')]: String(NOW) });
  const ok = await reportVersionIfChanged({ version: '1.2.0', userId: 'u2', storage: s, now: NOW, send: async () => {} });
  assert.equal(ok, true);
});

test('при ошибке не сохраняет и не бросает', async () => {
  const s = mem();
  const ok = await reportVersionIfChanged({ version: '1.3.0', userId: 'u1', storage: s, now: NOW, send: async () => { throw new Error('x'); } });
  assert.equal(ok, false);
  assert.equal(s.m[appVersionKey('u1')], undefined);
});

test('пустая версия или нет пользователя — ничего не делаем', async () => {
  assert.equal(await reportVersionIfChanged({ version: '', userId: 'u1', storage: mem(), send: async () => {} }), false);
  assert.equal(await reportVersionIfChanged({ version: '1', userId: '', storage: mem(), send: async () => {} }), false);
});
