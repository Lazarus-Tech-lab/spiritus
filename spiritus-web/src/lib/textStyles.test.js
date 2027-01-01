// node --test src/lib/textStyles.test.js — те же случаи, что TextStylesTest на Android.
import { test } from 'node:test';
import assert from 'node:assert/strict';
import { parseTextStyles, stripTextStyles, findHashtags, safeUrl, segmentText } from './textStyles.js';

test('bold and italic', () => {
  const p = parseTextStyles('a **b** __c__');
  assert.equal(p.plain, 'a b c');
  assert.deepEqual(p.spans.map((s) => [s.kind, s.start, s.end]), [['BOLD', 2, 3], ['ITALIC', 4, 5]]);
});
test('unclosed marker closes at line end', () => {
  const p = parseTextStyles('**open\nnext');
  assert.equal(p.plain, 'open\nnext');
  assert.deepEqual(p.spans[0], { start: 0, end: 4, kind: 'BOLD' });
});
test('marker before space stays text', () => assert.equal(stripTextStyles('цена ** 100'), 'цена ** 100'));
test('dash rules', () => {
  assert.equal(stripTextStyles('a--b ---'), 'a--b ---');
  assert.equal(parseTextStyles('--u--').spans[0].kind, 'UNDERLINE');
});
test('escape', () => assert.equal(stripTextStyles('\\*\\*x\\*\\*'), '**x**'));
test('escape: __init__ и маркеры из контракта #735', () => {
  assert.equal(stripTextStyles('\\_\\_init\\_\\_'), '__init__');
  assert.equal(stripTextStyles('\\~\\~a\\~\\~ \\|\\|b\\|\\| \\`c\\` \\[d\\] \\<u\\>'), '~~a~~ ||b|| `c` [d] <u>');
  assert.equal(stripTextStyles('a\\\\b'), 'a\\b');
  assert.equal(parseTextStyles('\\*\\*x\\*\\*').spans.length, 0);
});
test('escape: перед другим символом слеш остаётся', () => {
  assert.equal(stripTextStyles('C:\\dir \\a'), 'C:\\dir \\a');
  assert.equal(stripTextStyles('\\-\\-u\\-\\-'), '--u--');
});
test('escape: внутри кода не действует', () => {
  assert.equal(stripTextStyles('`a\\*b`'), 'a\\*b');
  assert.equal(stripTextStyles('```\na\\_b\n```'), 'a\\_b');
});
test('code block with lang', () => {
  const p = parseTextStyles('```kotlin\nval a = 1\n```');
  assert.equal(p.plain, 'val a = 1');
  assert.equal(p.spans[0].kind, 'PRE');
  assert.equal(p.spans[0].lang, 'kotlin');
});
test('quote lines merge', () => {
  const p = parseTextStyles('> a\n> b\nc');
  assert.equal(p.plain, 'a\nb\nc');
  assert.deepEqual(p.quotes, [{ start: 0, end: 4 }]);
});
test('links', () => {
  const p = parseTextStyles('see [site](https://x.ru) and https://y.ru.');
  assert.equal(p.plain, 'see site and https://y.ru.');
  assert.deepEqual(p.spans.map((s) => s.url), ['https://x.ru', 'https://y.ru']);
});
test('hashtags skip code and anchors', () => {
  const p = parseTextStyles('#тег a#b `#code` &#39; #ok_2');
  assert.deepEqual(findHashtags(p.plain, p.spans).map((t) => t.tag), ['#тег', '#ok_2']);
});
test('safeUrl blocks javascript', () => {
  assert.equal(safeUrl('javascript:alert(1)'), null);
  assert.equal(safeUrl('example.com/a'), 'https://example.com/a');
});
test('segments cover plain', () => {
  const p = parseTextStyles('x **y** #tag');
  assert.equal(segmentText(p).map((s) => s.text).join(''), p.plain);
});
test('code block without lang drops leading newline', () => {
  const p = parseTextStyles('```\nls -la\n```');
  assert.equal(p.plain, 'ls -la');
});
