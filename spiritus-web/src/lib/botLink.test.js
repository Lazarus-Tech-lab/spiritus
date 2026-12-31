import test from 'node:test';
import assert from 'node:assert/strict';
import { safeUrl, parseTextStyles } from './textStyles.js';
import { parseBotPath, parseBotLink, findBotLinkInText, startText, rememberPendingBot, readPendingBot, clearPendingBot } from './botLink.js';

test('parseBotPath', () => {
  assert.deepEqual(parseBotPath('/bot/my_bot', '?start=abc'), { username: 'my_bot', payload: 'abc' });
  assert.deepEqual(parseBotPath('/bot/my_bot/', ''), { username: 'my_bot', payload: '' });
  assert.equal(parseBotPath('/join/xx', ''), null);
  assert.equal(parseBotPath('/bot/a b', ''), null);
});

test('parseBotLink', () => {
  assert.deepEqual(parseBotLink('spiritus://bot/my_bot?start=p1'), { username: 'my_bot', payload: 'p1' });
  assert.deepEqual(parseBotLink('https://h.x/bot/my_bot?start=p1', 'h.x'), { username: 'my_bot', payload: 'p1' });
  assert.equal(parseBotLink('https://evil.x/bot/my_bot', 'h.x'), null);
  assert.equal(parseBotLink('spiritus://join/abc'), null);
  assert.equal(parseBotLink('мусор'), null);
});

test('findBotLinkInText и startText', () => {
  assert.equal(findBotLinkInText('смотри spiritus://bot/abc_bot?start=1 тут').username, 'abc_bot');
  assert.equal(findBotLinkInText('https://example.com/x'), null);
  assert.equal(startText(''), '/start');
  assert.equal(startText('p'), '/start p');
});

test('spiritus://bot/ без onBotLink не становится href', () => {
  assert.equal(safeUrl('spiritus://bot/abc_bot?start=1'), null);
  assert.equal(parseTextStyles('spiritus://bot/abc_bot?start=1').spans[0].kind, 'LINK');
});

test('pending в storage', () => {
  const m = new Map();
  const st = { setItem: (k, v) => m.set(k, v), getItem: (k) => m.get(k) ?? null, removeItem: (k) => m.delete(k) };
  rememberPendingBot({ username: 'a_bot', payload: 'z' }, st);
  assert.deepEqual(readPendingBot(st), { username: 'a_bot', payload: 'z' });
  clearPendingBot(st);
  assert.equal(readPendingBot(st), null);
});
