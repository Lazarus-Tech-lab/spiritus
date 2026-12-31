import { test } from 'node:test';
import assert from 'node:assert';
import {
  MAX_VIDEO_MESSAGE_SEC,
  VIDEO_MIME_CANDIDATES,
  clampDurationSec,
  pickVideoMimeType,
  videoExtensionFor,
  videoMessageFileName,
  cameraErrorText,
} from './videoRecorder.js';

test('MAX_VIDEO_MESSAGE_SEC: лимит совпадает с бэкендом (Attachment.java, ≤180с)', () => {
  assert.strictEqual(MAX_VIDEO_MESSAGE_SEC, 180);
});

test('clampDurationSec: зажимает в диапазон 1-180 (как coerceIn(1, 180) на Android)', () => {
  assert.strictEqual(clampDurationSec(0), 1);
  assert.strictEqual(clampDurationSec(1), 1);
  assert.strictEqual(clampDurationSec(42), 42);
  assert.strictEqual(clampDurationSec(179), 179);
  assert.strictEqual(clampDurationSec(180), 180);
  assert.strictEqual(clampDurationSec(181), 180);
  assert.strictEqual(clampDurationSec(300), 180);
  assert.strictEqual(clampDurationSec(-5), 1);
});

test('clampDurationSec: округляет дробные секунды', () => {
  assert.strictEqual(clampDurationSec(42.4), 42);
  assert.strictEqual(clampDurationSec(42.5), 43);
  assert.strictEqual(clampDurationSec(179.6), 180);
});

test('clampDurationSec: некорректные значения → 1 (бэкенд требует ≥1)', () => {
  assert.strictEqual(clampDurationSec(null), 1);
  assert.strictEqual(clampDurationSec(undefined), 1);
  assert.strictEqual(clampDurationSec(NaN), 1);
  assert.strictEqual(clampDurationSec(Infinity), 1);
  assert.strictEqual(clampDurationSec(-Infinity), 1);
  assert.strictEqual(clampDurationSec('abc'), 1);
});

test('pickVideoMimeType: выбирает первый поддерживаемый тип', () => {
  const supported = new Set(['video/webm;codecs=vp8', 'video/webm', 'video/mp4']);
  const picked = pickVideoMimeType((type) => supported.has(type));
  assert.strictEqual(picked, 'video/webm;codecs=vp8');
});

test('pickVideoMimeType: приоритет vp9 перед vp8 и webm', () => {
  const all = new Set(VIDEO_MIME_CANDIDATES);
  assert.strictEqual(pickVideoMimeType((type) => all.has(type)), 'video/webm;codecs=vp9');
});

test('pickVideoMimeType: только mp4 (Safari) — выбирает mp4', () => {
  const picked = pickVideoMimeType((type) => type === 'video/mp4');
  assert.strictEqual(picked, 'video/mp4');
});

test('pickVideoMimeType: ничего не поддерживается → null (MediaRecorder выберет сам)', () => {
  assert.strictEqual(pickVideoMimeType(() => false), null);
});

test('videoExtensionFor: webm/mp4/неизвестный тип', () => {
  assert.strictEqual(videoExtensionFor('video/webm;codecs=vp9'), 'webm');
  assert.strictEqual(videoExtensionFor('video/webm'), 'webm');
  assert.strictEqual(videoExtensionFor('video/mp4'), 'mp4');
  assert.strictEqual(videoExtensionFor('video/unknown'), 'webm');
  assert.strictEqual(videoExtensionFor(null), 'webm');
  assert.strictEqual(videoExtensionFor(undefined), 'webm');
});

test('videoMessageFileName: video_<timestamp>.<ext>', () => {
  assert.strictEqual(videoMessageFileName('video/webm', 1000), 'video_1000.webm');
  assert.strictEqual(videoMessageFileName('video/mp4', 2000), 'video_2000.mp4');
  // Без таймстампа — берёт Date.now() (просто проверяем форму)
  assert.match(videoMessageFileName('video/webm'), /^video_\d+\.webm$/);
});

test('cameraErrorText: отказ в разрешении — понятное сообщение', () => {
  const text = cameraErrorText({ name: 'NotAllowedError' });
  assert.ok(text.includes('камере') || text.includes('камеры'), 'упоминание камеры');
  assert.ok(text.length > 10);
  // Альтернативное имя ошибки из спецификации Permissions API
  assert.strictEqual(cameraErrorText({ name: 'PermissionDeniedError' }), text);
});

test('cameraErrorText: камера не найдена — понятное сообщение', () => {
  const text = cameraErrorText({ name: 'NotFoundError' });
  assert.ok(text.includes('не найдена'));
  assert.strictEqual(cameraErrorText({ name: 'DevicesNotFoundError' }), text);
});

test('cameraErrorText: камера занята — понятное сообщение', () => {
  const text = cameraErrorText({ name: 'NotReadableError' });
  assert.ok(text.includes('занята'));
  assert.strictEqual(cameraErrorText({ name: 'TrackStartError' }), text);
});

test('cameraErrorText: неизвестная ошибка — общий текст', () => {
  assert.strictEqual(cameraErrorText(null), cameraErrorText(undefined));
  assert.strictEqual(cameraErrorText({}), cameraErrorText({ name: 'Whatever' }));
  assert.ok(cameraErrorText({ name: 'Whatever' }).length > 10);
});