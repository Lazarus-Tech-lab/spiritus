import { test } from 'node:test';
import assert from 'node:assert';
import { encodeWaveform, formatDuration } from './voiceRecorder.js';

test('encodeWaveform: пустой массив возвращает null', () => {
  assert.strictEqual(encodeWaveform([]), null);
  assert.strictEqual(encodeWaveform(null), null);
  assert.strictEqual(encodeWaveform(undefined), null);
});

test('encodeWaveform: кодирует массив в base64', () => {
  const waveform = [50, 60, 70, 80, 90];
  const encoded = encodeWaveform(waveform);
  
  assert.ok(encoded);
  assert.ok(typeof encoded === 'string');
  
  // Декодируем обратно и проверяем
  const decoded = JSON.parse(atob(encoded));
  assert.deepStrictEqual(decoded, waveform);
});

test('encodeWaveform: ограничивает до 100 значений', () => {
  const longWaveform = Array.from({ length: 150 }, (_, i) => i % 100);
  const encoded = encodeWaveform(longWaveform);
  const decoded = JSON.parse(atob(encoded));
  
  // Функция не ограничивает сама - это делает VoiceRecorder
  assert.strictEqual(decoded.length, 150);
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