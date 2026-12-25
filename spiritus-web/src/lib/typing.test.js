// node --test src/lib/ — те же случаи, что ChatTypingTest на Android (#539).
import { test } from 'node:test';
import assert from 'node:assert/strict';
import { typingLabel } from './typing.js';

test('пустой список — подписи нет', () => {
  assert.equal(typingLabel([], true), null);
  assert.equal(typingLabel([], false), null);
  assert.equal(typingLabel(null, false), null);
});

test('личный чат — без имени', () => {
  assert.equal(typingLabel(['Аня'], true), 'печатает…');
  assert.equal(typingLabel(['Аня', 'Борис'], true), 'печатает…');
});

test('одно имя', () => {
  assert.equal(typingLabel(['Аня'], false), 'Аня печатает…');
});

test('два имени', () => {
  assert.equal(typingLabel(['Аня', 'Борис'], false), 'Аня и Борис печатают…');
});

test('три и больше — «и ещё N»', () => {
  assert.equal(typingLabel(['Аня', 'Борис', 'Вера'], false), 'Аня и ещё 2 печатают…');
  assert.equal(typingLabel(['Аня', 'Борис', 'Вера', 'Гля'], false), 'Аня и ещё 3 печатают…');
  // форма глагола по числу «ещё N»: 1 → печатает, 21 → печатает
  assert.equal(typingLabel(['Аня', 'Борис', 'Вера', 'Гля', 'Дима', 'Ева', 'Женя', 'Зоя', 'Илья', 'Катя', 'Лена', 'Маря', 'Ника', 'Оля', 'Петя', 'Рома', 'Соня', 'Тимур', 'Уля', 'Фера', 'Хря', 'Ця'], false), 'Аня и ещё 21 печатает…');
});

test('пустые и неизвестные имена не показываем', () => {
  assert.equal(typingLabel([null, '', '  '], false), 'Кто-то печатает…');
  // дубликаты отсеиваются: один известный — «печатает», а не «и ещё 0»
  assert.equal(typingLabel(['Аня', 'Аня', null], false), 'Аня печатает…');
});