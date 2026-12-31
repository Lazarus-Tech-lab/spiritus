import { test } from 'node:test';
import assert from 'node:assert/strict';
import { sessionDeviceLabel, sortSessions } from './sessions.js';

test('deviceName в приоритете', () => {
  assert.equal(sessionDeviceLabel({ deviceName: ' Pixel 8 ', userAgent: 'x' }), 'Pixel 8');
});

test('без deviceName — браузер и ОС из userAgent', () => {
  const ua = 'Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 Chrome/120.0 Safari/537.36';
  assert.equal(sessionDeviceLabel({ userAgent: ua }), 'Chrome · Linux');
});

test('ничего неизвестно', () => {
  assert.equal(sessionDeviceLabel({}), 'Неизвестное устройство');
});

test('текущая первой, затем по активности', () => {
  const r = sortSessions([
    { id: 'a', lastActivityAt: '2026-01-01T00:00:00Z' },
    { id: 'b', lastActivityAt: '2026-01-03T00:00:00Z' },
    { id: 'c', current: true, lastActivityAt: '2026-01-02T00:00:00Z' },
  ]);
  assert.deepEqual(r.map((s) => s.id), ['c', 'b', 'a']);
});
