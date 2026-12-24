// node --test src/lib/ — те же случаи, что EmojiSuggestTest на Android.
import { test } from 'node:test';
import assert from 'node:assert/strict';
import { makeEntry } from './emojiSearch.js';
import { triggerBeforeCursor, rank, autoReplaceRanges, isSpaceTyped, customEmojiToken } from './emojiSuggest.js';

const e = (emoji, short, ru, kw = []) => makeEntry(emoji, 0, short, ru, kw, null);
const dict = [
  e('👍', 'thumbs_up', 'палец вверх', ['лайк', 'like']),
  e('❤️', 'red_heart', 'красное сердце', ['сердце', 'love']),
  e('🙂', 'slightly_smiling_face', 'улыбка', ['smile']),
  e('😊', 'smiling_face', 'улыбающееся лицо', ['smile']),
];
const trig = (s) => triggerBeforeCursor(s, s.length);
const cc = (packId, stickerId, name, emojis, keywords = []) => ({ packId, stickerId, name, emojis, keywords });

test('trigger word at cursor', () => {
  const t = triggerBeforeCursor('привет лайк', 11);
  assert.equal(t.start, 7); assert.equal(t.word, 'лайк'); assert.equal(t.kind, 'WORD');
});
test('trigger cursor in middle', () => {
  const t = triggerBeforeCursor('лайк дальше', 4);
  assert.equal(t.start, 0); assert.equal(t.word, 'лайк');
});
test('trigger emoticon', () => assert.equal(triggerBeforeCursor('a :)', 4).kind, 'EMOTICON'));
test('trigger colon needs two chars', () => {
  assert.equal(triggerBeforeCursor(':h', 2), null);
  const t = triggerBeforeCursor('x :he', 5);
  assert.equal(t.kind, 'COLON'); assert.equal(t.query, 'he');
  assert.equal(triggerBeforeCursor(':heart:', 7).query, 'heart');
});
test('trigger null for mention, space, empty', () => {
  assert.equal(triggerBeforeCursor('@ivan', 5), null);
  assert.equal(triggerBeforeCursor('слово ', 6), null);
  assert.equal(triggerBeforeCursor('', 0), null);
  assert.equal(triggerBeforeCursor('а', 1), null);
});
test('recents first', () => assert.deepEqual(rank(dict, trig('smile'), ['😊'])[0], { type: 'standard', emoji: '😊' }));
test('exact before partial', () => assert.deepEqual(rank(dict, trig('улыбка'))[0], { type: 'standard', emoji: '🙂' }));
test('custom by name first, secondary last', () => {
  const byName = cc('p1', 's1', 'like_cat', ['🐱']);
  const primary = cc('p1', 's2', 'cat', ['👍']);
  const secondary = cc('p2', 's3', 'dog', ['🐶', '👍']);
  const r = rank(dict, trig('лайк'), [], [secondary, primary]);
  assert.deepEqual(r[0], { type: 'custom', item: primary });
  assert.deepEqual(r.at(-1), { type: 'custom', item: secondary });
  assert.ok(r.some((x) => x.type === 'standard' && x.emoji === '👍'));
  assert.deepEqual(rank(dict, trig('like'), [], [byName])[0], { type: 'custom', item: byName });
});
test('same name in different packs all shown', () => {
  const a = cc('p1', 's1', 'party', ['🎉']);
  const b = cc('p2', 's2', 'party', ['🎊']);
  assert.deepEqual(rank(dict, trig('party'), [], [a, b]), [{ type: 'custom', item: a }, { type: 'custom', item: b }]);
});
test('emoticon ranking', () => assert.deepEqual(rank(dict, trig(':)'))[0], { type: 'standard', emoji: '🙂' }));
test('auto replace tokens', () => {
  const r = autoReplaceRanges('ok :) и :red_heart: ну :nope:', dict);
  assert.deepEqual(r.map((x) => x[2]), ['🙂', '❤️']);
  assert.deepEqual([r[0][0], r[0][1]], [3, 5]);
});
test('auto replace only at cursor token', () => {
  const r = autoReplaceRanges(':) :) ', dict, 5);
  assert.equal(r.length, 1); assert.equal(r[0][0], 3);
});
// #498
test('space typed only on insert', () => {
  assert.ok(isSpaceTyped(':)', ':) ', 3));
  assert.ok(!isSpaceTyped(':) ', ':)', 2)); // Backspace
  assert.ok(!isSpaceTyped('a :) ', 'a :) ', 5)); // смена курсора
  assert.ok(!isSpaceTyped('ab', 'a b', 1));
  assert.ok(!isSpaceTyped('', 'a b', 3)); // вставка фрагмента
});
test('custom emoji token format', () => {
  const U = '11111111-1111-1111-1111-111111111111';
  const V = '22222222-2222-2222-2222-222222222222';
  assert.equal(customEmojiToken({ id: V, emojis: ['😀', '🙂'] }, U), `<:😀:${U}:${V}>`);
});
