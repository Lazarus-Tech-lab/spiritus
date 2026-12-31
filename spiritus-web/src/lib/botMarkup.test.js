import test from 'node:test';
import assert from 'node:assert/strict';
import {
  parseMarkup, buttonAction, inlineRows, activeReplyMarkup, callbackOutcome,
  filterCommands, formatCommand, commandTrigger,
} from './botMarkup.js';

test('buttonAction: типы', () => {
  assert.deepEqual(buttonAction({ text: 'a', callback_data: 'x' }), { type: 'callback', data: 'x' });
  assert.equal(buttonAction({ text: 'a', url: 'https://e.x' }).type, 'url');
  assert.deepEqual(buttonAction({ text: 'a', copy_text: { text: 'c' } }), { type: 'copy', text: 'c' });
  assert.equal(buttonAction({ text: 'a', switch_inline_query: 'q' }).currentChat, false);
  assert.equal(buttonAction({ text: 'a', switch_inline_query_current_chat: '' }).currentChat, true);
  assert.equal(buttonAction({ text: 'a', web_app: {} }), null);
  assert.equal(buttonAction(null), null);
});

test('мусорный JSON не падает', () => {
  assert.equal(parseMarkup('{bad'), null);
  assert.equal(parseMarkup('[1]'), null);
  assert.deepEqual(inlineRows('{bad'), []);
  assert.deepEqual(inlineRows({ inline_keyboard: 'x' }), []);
});

test('inlineRows из строки', () => {
  const rows = inlineRows(JSON.stringify({ inline_keyboard: [[{ text: 'A', callback_data: '1' }, { text: 'B', foo: 1 }], []] }));
  assert.equal(rows.length, 1);
  assert.equal(rows[0][1].action, null);
});

const isBot = (m) => m.bot;
test('activeReplyMarkup: последняя клавиатура, remove, force_reply, one_time', () => {
  const kb = { keyboard: [['a', { text: 'b' }]], resize_keyboard: true, one_time_keyboard: true, input_field_placeholder: 'ph' };
  const msgs = [{ id: 1, bot: true, replyMarkup: JSON.stringify(kb) }, { id: 2, bot: false, replyMarkup: '{"remove_keyboard":true}' }];
  const a = activeReplyMarkup(msgs, isBot);
  assert.deepEqual(a.rows, [['a', 'b']]);
  assert.ok(a.resize && a.oneTime);
  assert.equal(a.placeholder, 'ph');
  msgs.push({ id: 3, bot: true, replyMarkup: { remove_keyboard: true } });
  assert.equal(activeReplyMarkup(msgs, isBot), null);
  msgs.push({ id: 4, bot: true, replyMarkup: { force_reply: true } });
  assert.equal(activeReplyMarkup(msgs, isBot).kind, 'force_reply');
  assert.equal(activeReplyMarkup([], isBot), null);
});

test('callbackOutcome', () => {
  assert.equal(callbackOutcome({ text: 'hi' }).kind, 'toast');
  assert.equal(callbackOutcome({ text: 'hi', showAlert: true }).kind, 'alert');
  assert.equal(callbackOutcome({ url: 'https://x' }).kind, 'url');
  assert.equal(callbackOutcome({}).kind, 'none');
  assert.equal(callbackOutcome(null).kind, 'none');
});

test('команды: фильтр и формат', () => {
  const cmds = [{ command: 'start', botUsername: 'b_bot' }, { command: 'help', botUsername: 'b_bot' }];
  assert.equal(filterCommands(cmds, '/st').length, 1);
  assert.equal(filterCommands(cmds, '').length, 2);
  assert.equal(formatCommand(cmds[0], 'GROUP'), '/start@b_bot');
  assert.equal(formatCommand(cmds[0], 'DIRECT'), '/start');
  assert.equal(commandTrigger('/he'), 'he');
  assert.equal(commandTrigger('/he x'), null);
  assert.equal(commandTrigger('a /he'), null);
});
