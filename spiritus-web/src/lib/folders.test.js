// node --test src/lib/ — логика папок чатов (#540), те же правила, что ChatListState на Android.
import test from 'node:test';
import assert from 'node:assert/strict';

import {
  NO_FOLDER,
  sortFolders,
  matchesFolder,
  filterChatsByFolder,
  ensureSelectionAlive,
  normalizeFolderTitle,
} from './folders.js';

test('sortFolders: по sortOrder, null — в конец, затем по заголовку', () => {
  const sorted = sortFolders([
    { id: '3', title: 'Вера', sortOrder: null },
    { id: '1', title: 'Бета', sortOrder: 2 },
    { id: '2', title: 'Альфа', sortOrder: 1 },
  ]);
  assert.deepEqual(sorted.map((f) => f.id), ['2', '1', '3']);
  const sameOrder = sortFolders([
    { id: 'a', title: 'Я', sortOrder: 1 },
    { id: 'b', title: 'А', sortOrder: 1 },
  ]);
  assert.deepEqual(sameOrder.map((f) => f.id), ['b', 'a']);
  assert.deepEqual(sortFolders(null), []);
});

test('matchesFolder: «Все» — все, «Без папки» — chatFolderId null, иначе — точное совпадение', () => {
  const withFolder = { id: 'c1', chatFolderId: 'f1' };
  const without = { id: 'c2', chatFolderId: null };
  assert.equal(matchesFolder(without, null), true);
  assert.equal(matchesFolder(withFolder, null), true);
  assert.equal(matchesFolder(withFolder, NO_FOLDER), false);
  assert.equal(matchesFolder(without, NO_FOLDER), true);
  assert.equal(matchesFolder(withFolder, 'f1'), true);
  assert.equal(matchesFolder(withFolder, 'f2'), false);
  assert.equal(matchesFolder(undefined, NO_FOLDER), true);
});

test('filterChatsByFolder: сохраняет порядок сервера (закреплённые сверху)', () => {
  const chats = [
    { id: 'p1', chatFolderId: null },
    { id: 'a', chatFolderId: 'f1' },
    { id: 'p2', chatFolderId: 'f1' },
    { id: 'b', chatFolderId: null },
  ];
  assert.deepEqual(filterChatsByFolder(chats, null).map((c) => c.id), ['p1', 'a', 'p2', 'b']);
  assert.deepEqual(filterChatsByFolder(chats, NO_FOLDER).map((c) => c.id), ['p1', 'b']);
  assert.deepEqual(filterChatsByFolder(chats, 'f1').map((c) => c.id), ['a', 'p2']);
  assert.deepEqual(filterChatsByFolder(null, null), []);
});

test('ensureSelectionAlive: удалённая папка → «Все», остальные ключи не трогаем', () => {
  assert.equal(ensureSelectionAlive([{ id: 'f1' }], 'f1'), 'f1');
  assert.equal(ensureSelectionAlive([], 'f1'), null);
  assert.equal(ensureSelectionAlive([], null), null);
  assert.equal(ensureSelectionAlive([], NO_FOLDER), NO_FOLDER);
  assert.equal(ensureSelectionAlive(null, 'f1'), null);
});

test('normalizeFolderTitle: trim и обрезка до 64 символов', () => {
  assert.equal(normalizeFolderTitle('  Рабочее  '), 'Рабочее');
  assert.equal(normalizeFolderTitle(null), '');
  assert.equal(normalizeFolderTitle('я'.repeat(80)).length, 64);
});