// node --test src/lib/ — те же случаи, что EmojiSearchTest на Android (реальный словарь public/emoji_dict.tsv).
import { test } from 'node:test';
import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';
import { parseDict, search, makeEntry, withTone, TONES } from './emojiSearch.js';

const dict = parseDict(readFileSync(new URL('../../public/emoji_dict.tsv', import.meta.url), 'utf8'));
const top = (q, n = 3) => search(dict, q, n).map((e) => e.emoji);

test('dictionary is full', () => assert.ok(dict.length > 1500));
test('russian', () => {
  assert.ok(top('лайк').includes('👍'));
  assert.equal(top('огонь')[0], '🔥');
  assert.ok(top('сердце', 5).includes('❤️'));
});
test('english', () => {
  assert.equal(top('fire')[0], '🔥');
  assert.ok(top('thumbs up').includes('👍'));
});
test('emoticons', () => {
  assert.ok(['🙂', '😊'].includes(top(':)')[0]));
  assert.equal(top(';)')[0], '😉');
  assert.equal(top('<3')[0], '❤️');
  assert.equal(top(':P')[0], '😛');
  assert.equal(top(':O')[0], '😮');
  assert.equal(top(':D')[0], '😃');
});
test('yo equals ye', () => {
  assert.deepEqual(search(dict, 'ёж', 5), search(dict, 'еж', 5));
  assert.ok(search(dict, 'ёж').length > 0);
});
test('case insensitive', () => assert.deepEqual(top('FIRE'), top('fire')));
test('order', () => {
  const mk = (e, n, k) => makeEntry(e, 0, n, n, k.split('|').filter(Boolean), null);
  const d = [mk('A', 'xxx', 'котенок'), mk('B', 'котик', ''), mk('C', 'кот', ''), mk('E', 'yyy', 'кот'), mk('D', 'большой кот', '')];
  assert.deepEqual(search(d, 'кот').map((e) => e.emoji), ['C', 'E', 'B', 'D', 'A']);
});
test('word start only', () => assert.ok(search(dict, 'ogon').every((e) => e.emoji !== '🔥')));
test('tone', () => {
  const like = dict.find((e) => e.emoji === '👍');
  assert.equal(withTone(like, null), '👍');
  assert.equal(withTone(like, TONES[2]), '👍🏽');
});
