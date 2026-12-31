import { test } from 'node:test';
import assert from 'node:assert';
import { encodeWaveform, decodeWaveform, formatDuration } from './voiceRecorder.js';

test('encodeWaveform: пустой массив возвращает null', () => {
  assert.strictEqual(encodeWaveform([]), null);
  assert.strictEqual(encodeWaveform(null), null);
  assert.strictEqual(encodeWaveform(undefined), null);
});

test('encodeWaveform: кодирует в base64 сырых байт (формат бэкенда)', () => {
  // Контракт: base64 от ≤100 байт, 1 байт = 1 точка (Attachment.setWaveform).
  const waveform = [0, 50, 100];
  const encoded = encodeWaveform(waveform);

  assert.ok(encoded);
  const bytes = Buffer.from(encoded, 'base64');
  assert.strictEqual(bytes.length, 3);
  assert.strictEqual(bytes[0], 0);
  assert.strictEqual(bytes[1], Math.round(0.5 * 255));
  assert.strictEqual(bytes[2], 255);
});

test('encodeWaveform: сжимает до 100 точек пиками (как WaveformCodec на Android)', () => {
  const longWaveform = Array.from({ length: 250 }, (_, i) => i % 100);
  const encoded = encodeWaveform(longWaveform);
  const bytes = Buffer.from(encoded, 'base64');

  assert.strictEqual(bytes.length, 100);
  // Пики сохраняются: в каждом отрезке берётся максимум
  assert.strictEqual(Math.max(...bytes), Math.round(0.99 * 255));
});

test('decodeWaveform: декодирует base64 байт в амплитуды 0-100', () => {
  const encoded = encodeWaveform([0, 50, 100]);
  const decoded = decodeWaveform(encoded);
  assert.deepStrictEqual(decoded, [0, Math.round((Math.round(0.5 * 255) / 255) * 100), 100]);
});

test('decodeWaveform: невалидный вход возвращает null', () => {
  assert.strictEqual(decodeWaveform(null), null);
  assert.strictEqual(decodeWaveform(''), null);
  assert.strictEqual(decodeWaveform('!!!not-base64!!!'), null);
  // Plain JSON-массив — обратная совместимость
  assert.deepStrictEqual(decodeWaveform('[10, 20]'), [10, 20]);
  assert.deepStrictEqual(decodeWaveform([1, 2, 3]), [1, 2, 3]);
});

test('formatDuration: форматирует секунды в MM:SS', () => {
  assert.strictEqual(formatDuration(0), '0:00');
  assert.strictEqual(formatDuration(5), '0:05');
  assert.strictEqual(formatDuration(59), '0:59');
  assert.strictEqual(formatDuration(60), '1:00');
  assert.strictEqual(formatDuration(65), '1:05');
  assert.strictEqual(formatDuration(125), '2:05');
  assert.strictEqual(formatDuration(3600), '60:00');
});

test('formatDuration: обрабатывает некорректные значения', () => {
  assert.strictEqual(formatDuration(null), '0:00');
  assert.strictEqual(formatDuration(undefined), '0:00');
  assert.strictEqual(formatDuration(-10), '0:00');
  assert.strictEqual(formatDuration(NaN), '0:00');
});

test('formatDuration: добавляет ведущий ноль к секундам', () => {
  assert.strictEqual(formatDuration(61), '1:01');
  assert.strictEqual(formatDuration(123), '2:03');
  assert.strictEqual(formatDuration(605), '10:05');
});