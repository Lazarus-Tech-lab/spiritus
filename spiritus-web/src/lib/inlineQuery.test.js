import test from 'node:test';
import assert from 'node:assert/strict';
import { parseInlineTrigger, filterInlineResults, appendInlineResults, inlineText, tagInlineResults } from './inlineQuery.js';

test('слияние страниц хранит queryId своей страницы', () => {
  const p1 = tagInlineResults([{ id: 'a', type: 'photo' }], 'q1');
  const all = appendInlineResults(p1, [{ id: 'a', type: 'photo' }, { id: 'b', type: 'gif' }], 'q2');
  assert.deepEqual(all.map((r) => [r.id, r.queryId]), [['a', 'q1'], ['b', 'q2']]);
});

test('триггер', () => {
  assert.deepEqual(parseInlineTrigger('@gif_bot cats'), { botUsername: 'gif_bot', query: 'cats' });
  assert.deepEqual(parseInlineTrigger('@gif_bot '), { botUsername: 'gif_bot', query: '' });
  assert.equal(parseInlineTrigger('@gif_bot'), null);
  assert.equal(parseInlineTrigger('@user hi'), null);
  assert.equal(parseInlineTrigger('hi @gif_bot x'), null);
});

test('фильтр типов и offset', () => {
  const a = filterInlineResults([{ id: 1, type: 'photo' }, { id: 2, type: 'video' }, null, { id: 3, type: 'article' }]);
  assert.deepEqual(a.map((r) => r.id), [1, 3]);
  assert.deepEqual(appendInlineResults(a, [{ id: 3, type: 'article' }, { id: 4, type: 'gif' }]).map((r) => r.id), [1, 3, 4]);
  assert.equal(inlineText('b_bot', 'q'), '@b_bot q');
});
