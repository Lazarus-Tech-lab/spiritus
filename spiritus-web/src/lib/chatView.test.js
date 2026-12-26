import test from 'node:test';
import assert from 'node:assert/strict';
import { SAVED_CHAT_TITLE, channelAvatar, displayChatTitle, isSavedChat } from './chatView.js';

test('SELF — отдельный чат «Избранное», а не личный диалог', () => {
  const saved = { id: 'self-1', type: 'SELF', title: 'И', participants: [{ userId: 'me', displayName: 'Я' }] };
  assert.equal(isSavedChat(saved), true);
  assert.equal(displayChatTitle(saved), SAVED_CHAT_TITLE);
  assert.equal(channelAvatar(saved), null);
  assert.equal(isSavedChat({ type: 'DIRECT' }), false);
  assert.equal(displayChatTitle({ type: 'DIRECT' }), null);
});

test('аватар GROUP/CHANNEL берётся из chat.avatarUrl и версионируется', () => {
  const chat = { id: 'c1', type: 'CHANNEL', title: 'Новости', avatarUrl: '/api/public/chats/c1/avatar', updatedAt: '2026-12-26T10:00:00Z' };
  assert.deepEqual(channelAvatar(chat), {
    id: 'c1',
    avatarUrl: '/api/public/chats/c1/avatar',
    updatedAt: '2026-12-26T10:00:00Z',
  });
  assert.equal(displayChatTitle(chat), 'Новости');
  assert.deepEqual(channelAvatar({ ...chat, type: 'GROUP', title: '' }), {
    id: 'c1',
    avatarUrl: '/api/public/chats/c1/avatar',
    updatedAt: '2026-12-26T10:00:00Z',
  });
  assert.equal(displayChatTitle({ type: 'GROUP', title: '' }), 'Беседа');
  assert.equal(displayChatTitle({ type: 'CHANNEL', title: '' }), 'Канал');
});

test('нет avatarUrl — фолбэк на инициалы', () => {
  assert.equal(channelAvatar({ id: 'c2', type: 'GROUP', title: 'Команда' }), null);
  assert.equal(channelAvatar(null), null);
  assert.equal(displayChatTitle(null), 'Чат');
});
