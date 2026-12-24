import { test } from 'node:test';
import assert from 'node:assert/strict';
import { createPacksStore } from './packsStore.js';

function fakeApi() {
  const calls = { list: 0, detail: 0 };
  return {
    calls,
    listMyStickerPacks: async () => { calls.list++; return [{ id: 'a' }, { id: 'b' }]; },
    stickerPackDetail: async (id) => { calls.detail++; if (id === 'b') throw new Error('x'); return { stickers: [{ id: `${id}1` }] }; },
  };
}

test('load: параллельные детали, сбой одного пака не роняет остальные', async () => {
  const api = fakeApi();
  const store = createPacksStore(api);
  const r = await store.load('EMOJI');
  assert.equal(r.length, 2);
  assert.equal(r[0].stickers[0].id, 'a1');
  assert.deepEqual(r[1].stickers, []);
});

test('load: кэш, общий запрос, force и устаревание', async () => {
  const api = fakeApi();
  let t = 1;
  const store = createPacksStore(api, () => t);
  await Promise.all([store.load('EMOJI'), store.load('EMOJI')]);
  assert.equal(api.calls.list, 1);
  t = 1000; await store.load('EMOJI');
  assert.equal(api.calls.list, 1);
  t = 10 * 60 * 1000; await store.load('EMOJI');
  assert.equal(api.calls.list, 2);
  await store.load('EMOJI', { force: true });
  assert.equal(api.calls.list, 3);
});

test('invalidate: следующий load идёт на сервер; subscribe уведомляет', async () => {
  const api = fakeApi();
  const store = createPacksStore(api, () => 5000);
  const seen = [];
  store.subscribe((k) => seen.push(k));
  await store.load('STICKER');
  store.invalidate('STICKER');
  await store.load('STICKER');
  assert.equal(api.calls.list, 2);
  assert.deepEqual(seen, ['STICKER', 'STICKER']);
  assert.equal(store.peek('STICKER').length, 2);
});
