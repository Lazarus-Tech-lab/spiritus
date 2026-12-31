import test from 'node:test';
import assert from 'node:assert/strict';
import { botPresence, isBotUser, isSystemUser } from './botUi.js';

test('botPresence', () => {
  assert.equal(botPresence({ kind: 'BOT' }), 'бот');
  assert.equal(botPresence({ isBot: true }), 'бот');
  assert.equal(botPresence({ kind: 'SYSTEM' }), 'служебный');
  assert.equal(botPresence({ kind: 'USER' }), '');
  assert.equal(botPresence(null), '');
  assert.ok(isBotUser({ kind: 'BOT' }) && !isSystemUser({ kind: 'BOT' }));
});
