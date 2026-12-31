// node --test src/lib/ — чистая логика тем и размера текста (#541).
import { test } from 'node:test';
import assert from 'node:assert/strict';
import {
  normalizeThemeMode,
  resolveTheme,
  themeColorFor,
  normalizeFontSize,
  fontScaleOf,
  readThemeMode,
  readFontSize,
  FONT_SIZES,
  THEME_MODES,
  THEME_COLOR_DARK,
  THEME_COLOR_LIGHT,
} from './theme.js';

test('нормализация режима: unknown/пустое → system, старое "dark" работает', () => {
  assert.equal(normalizeThemeMode('light'), 'light');
  assert.equal(normalizeThemeMode('dark'), 'dark'); // значение редизайна #602
  assert.equal(normalizeThemeMode('system'), 'system');
  assert.equal(normalizeThemeMode(null), 'system'); // отсутствие ключа
  assert.equal(normalizeThemeMode(''), 'system');
  assert.equal(normalizeThemeMode('night'), 'system'); // мусор
});

test('resolveTheme: light/dark игнорируют систему, system следует за prefersDark', () => {
  assert.equal(resolveTheme('light', true), 'light');
  assert.equal(resolveTheme('light', false), 'light');
  assert.equal(resolveTheme('dark', false), 'dark');
  assert.equal(resolveTheme('dark', true), 'dark');
  assert.equal(resolveTheme('system', true), 'dark');
  assert.equal(resolveTheme('system', false), 'light');
});

test('theme-color мета соответствует теме', () => {
  assert.equal(themeColorFor('dark'), THEME_COLOR_DARK);
  assert.equal(themeColorFor('light'), THEME_COLOR_LIGHT);
  assert.equal(themeColorFor('system'), THEME_COLOR_LIGHT); // итог — light|dark
});

test('размер текста: неизвестное → normal, масштаб 0.9/1/1.1', () => {
  assert.deepEqual(Object.keys(FONT_SIZES), ['compact', 'normal', 'large']);
  assert.equal(normalizeFontSize('compact'), 'compact');
  assert.equal(normalizeFontSize('large'), 'large');
  assert.equal(normalizeFontSize(null), 'normal');
  assert.equal(normalizeFontSize('huge'), 'normal');
  assert.equal(fontScaleOf('compact'), 0.9);
  assert.equal(fontScaleOf('normal'), 1);
  assert.equal(fontScaleOf('large'), 1.1);
  assert.equal(fontScaleOf('anything'), FONT_SIZES.normal);
});

test('чтение из localStorage без DOM — дефолты system/normal (не падает)', () => {
  // в node:test localStorage нет — хелперы обязаны молча отдать дефолты
  assert.equal(readThemeMode(), 'system');
  assert.equal(readFontSize(), 'normal');
});

test('все режимы темы перечислены для настроек', () => {
  assert.deepEqual(THEME_MODES, ['system', 'light', 'dark']);
});