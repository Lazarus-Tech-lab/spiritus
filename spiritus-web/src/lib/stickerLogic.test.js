import { test } from 'node:test';
import assert from 'node:assert/strict';
import {
  parseList, parseEmojis, validateEmojiForm, isDuplicateNameError, moveItem, orderIfChanged,
  isStale, matchCustoms, findGifPack, stickerQuery, suggestStickers,
} from './stickerLogic.js';

const st = (id, name, emojis, keywords = []) => ({ id, name, emojis, keywords });
const pk = (id, ...stickers) => ({ pack: { id }, stickers });

test('parseList: trim и дубли без регистра', () => {
  assert.deepEqual(parseList(' кот, Кот,пёс ,, '), ['кот', 'пёс']);
});

test('parseEmojis: графемы, пробелы игнорируются', () => {
  assert.deepEqual(parseEmojis('😀 👍🏽, ❤️'), ['😀', '👍🏽', '❤️']);
});

test('validateEmojiForm: имя, эмодзи, ключи, файл', () => {
  const ok = { name: 'cat_1', emojis: ['😺'], keywords: [], file: { type: 'image/gif' }, isNew: true };
  assert.deepEqual(validateEmojiForm(ok), {});
  assert.ok(validateEmojiForm({ ...ok, name: 'a' }).name);
  assert.ok(validateEmojiForm({ ...ok, name: 'a'.repeat(33) }).name);
  assert.ok(validateEmojiForm({ ...ok, name: 'cat!' }).name);
  assert.ok(validateEmojiForm({ ...ok, emojis: [] }).emojis);
  assert.ok(validateEmojiForm({ ...ok, keywords: Array(21).fill('k') }).keywords);
  assert.ok(validateEmojiForm({ ...ok, file: null }).file);
  assert.ok(validateEmojiForm({ ...ok, file: { type: 'image/jpeg' } }).file);
  assert.deepEqual(validateEmojiForm({ ...ok, file: null, isNew: false }), {});
});

test('validateEmojiForm: дубль имени без регистра, своё имя не дубль', () => {
  const f = { name: 'Кот', emojis: ['😺'], isNew: false };
  assert.ok(validateEmojiForm(f, ['кот']).name);
  assert.deepEqual(validateEmojiForm(f, ['кот'], 'КОТ'), {});
});

test('isDuplicateNameError', () => {
  assert.ok(isDuplicateNameError({ code: 'err_duplicate_name' }));
  assert.ok(isDuplicateNameError({ message: 'Имя уже есть' }));
  assert.ok(!isDuplicateNameError({ message: 'bad file' }));
});

test('moveItem и orderIfChanged', () => {
  const l = [{ id: 'a' }, { id: 'b' }, { id: 'c' }];
  assert.deepEqual(moveItem(l, 0, 2).map((p) => p.id), ['b', 'c', 'a']);
  assert.equal(moveItem(l, 1, 1), l);
  assert.equal(orderIfChanged(l, l.slice()), null);
  assert.deepEqual(orderIfChanged(l, moveItem(l, 2, 0)), ['c', 'a', 'b']);
});

test('isStale', () => {
  assert.ok(isStale(0));
  assert.ok(!isStale(1000, 2000, 5000));
  assert.ok(isStale(1000, 9000, 5000));
});

test('matchCustoms: ё = е, регистр', () => {
  const packs = [pk('p', st('1', 'Ёжик', ['🦔']), st('2', 'dog', ['🐶'], ['Щенок']))];
  assert.equal(matchCustoms(packs, 'ежик').length, 1);
  assert.equal(matchCustoms(packs, 'ЁЖ').length, 1);
  assert.equal(matchCustoms(packs, 'щен').length, 1);
  assert.equal(matchCustoms(packs, '').length, 0);
});

test('findGifPack: только свой пак GIF', () => {
  const packs = [{ id: '1', title: 'GIF', ownerId: 'x' }, { id: '2', title: 'GIF', ownerId: 'me' }];
  assert.equal(findGifPack(packs, 'me').id, '2');
  assert.equal(findGifPack([], 'me'), null);
});

test('stickerQuery: одно слово или эмодзи', () => {
  assert.equal(stickerQuery(' привет '), 'привет');
  assert.equal(stickerQuery('😀'), '😀');
  assert.equal(stickerQuery('два слова'), null);
  assert.equal(stickerQuery(''), null);
});

test('suggestStickers: недавние → избранные → установленные → публичные', () => {
  const mine = [pk('p1', st('a', 'cat', ['😺']), st('b', 'cat2', ['😺']), st('c', 'cat3', ['😺']))];
  const pub = [pk('p2', st('d', 'cat4', ['😺']))];
  const r = suggestStickers('😺', { recents: ['p1:c'], favorites: ['p1:b'], packs: mine, publicPacks: pub });
  assert.deepEqual(r.map((x) => x.sticker.id), ['c', 'b', 'a', 'd']);
  assert.deepEqual(r.map((x) => x.source), ['recent', 'favorite', 'installed', 'public']);
});

test('suggestStickers: onlyMine, по слову, ё=е, не по фразе', () => {
  const mine = [pk('p1', st('a', 'ёжик', ['🦔']))];
  const pub = [pk('p2', st('d', 'ежик2', ['🦔']))];
  assert.equal(suggestStickers('ежик', { packs: mine, publicPacks: pub }).length, 2);
  assert.equal(suggestStickers('ежик', { packs: mine, publicPacks: pub, onlyMine: true }).length, 1);
  assert.equal(suggestStickers('ежик ежик', { packs: mine }).length, 0);
  assert.equal(suggestStickers('🦔', { packs: mine }).length, 1);
});

test('suggestStickers: эмодзи с оттенком совпадает по searchKey', () => {
  const mine = [pk('p1', st('a', 'ok', ['👍']))];
  assert.equal(suggestStickers('👍🏽', { packs: mine }).length, 1);
});
