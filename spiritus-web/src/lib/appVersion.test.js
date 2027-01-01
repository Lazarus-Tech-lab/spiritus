import test from 'node:test';
import assert from 'node:assert/strict';
import { APP_VERSION_KEY, reportVersionIfChanged } from './appVersion.js';

function mem(initial = {}) {
  const m = { ...initial };
  return { getItem: (k) => (k in m ? m[k] : null), setItem: (k, v) => { m[k] = v; }, m };
}

test('отправляет и сохраняет при новой версии', async () => {
  const s = mem();
  const sent = [];
  const ok = await reportVersionIfChanged({ version: '1.2.0', storage: s, send: async (v) => sent.push(v) });
  assert.equal(ok, true);
  assert.deepEqual(sent, ['1.2.0']);
  assert.equal(s.m[APP_VERSION_KEY], '1.2.0');
});

test('не отправляет, если версия та же', async () => {
  const s = mem({ [APP_VERSION_KEY]: '1.2.0' });
  let called = false;
  const ok = await reportVersionIfChanged({ version: '1.2.0', storage: s, send: async () => { called = true; } });
  assert.equal(ok, false);
  assert.equal(called, false);
});

test('при ошибке не сохраняет и не бросает', async () => {
  const s = mem();
  const ok = await reportVersionIfChanged({ version: '1.3.0', storage: s, send: async () => { throw new Error('x'); } });
  assert.equal(ok, false);
  assert.equal(s.m[APP_VERSION_KEY], undefined);
});

test('пустая версия — ничего не делаем', async () => {
  assert.equal(await reportVersionIfChanged({ version: '', storage: mem(), send: async () => {} }), false);
});
