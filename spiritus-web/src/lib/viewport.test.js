import test from 'node:test';
import assert from 'node:assert/strict';
import { BASE_VIEWPORT, viewportContent } from './viewport.js';

test('обычный экран оставляет width=device-width', () => {
  assert.equal(viewportContent(320), BASE_VIEWPORT);
  assert.equal(viewportContent(390), BASE_VIEWPORT);
  assert.equal(viewportContent(1440), BASE_VIEWPORT);
});

test('узкий экран получает layout viewport 320px и масштаб вписания', () => {
  assert.equal(viewportContent(280), 'width=320, initial-scale=0.875, viewport-fit=cover');
  assert.equal(viewportContent(240), 'width=320, initial-scale=0.75, viewport-fit=cover');
});

test('неизвестная ширина не меняет viewport', () => {
  assert.equal(viewportContent(0), BASE_VIEWPORT);
  assert.equal(viewportContent(null), BASE_VIEWPORT);
  assert.equal(viewportContent('abc'), BASE_VIEWPORT);
});
