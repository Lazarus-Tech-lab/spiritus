// #545: тесты чистой логики расшифровки голосовых (node --test).
import { test } from 'node:test';
import assert from 'node:assert/strict';
import {
  transcriptState,
  transcriptText,
  canRequestTranscription,
} from './transcript.js';

const voice = (transcription) => ({ kind: 'VOICE', transcription });

test('transcriptState: нет вложения/расшифровки — none', () => {
  assert.equal(transcriptState(null), 'none');
  assert.equal(transcriptState(undefined), 'none');
  assert.equal(transcriptState({ kind: 'VOICE' }), 'none');
  assert.equal(transcriptState({ kind: 'VOICE', transcription: null }), 'none');
  assert.equal(transcriptState({ kind: 'VOICE', transcription: {} }), 'none');
});

test('transcriptState: PENDING — pending', () => {
  assert.equal(transcriptState(voice({ status: 'PENDING', text: null })), 'pending');
});

test('transcriptState: DONE с текстом — ready', () => {
  assert.equal(transcriptState(voice({ status: 'DONE', text: 'привет' })), 'ready');
});

test('transcriptState: DONE без текста (пусто/пробелы) — empty', () => {
  assert.equal(transcriptState(voice({ status: 'DONE', text: null })), 'empty');
  assert.equal(transcriptState(voice({ status: 'DONE', text: '' })), 'empty');
  assert.equal(transcriptState(voice({ status: 'DONE', text: '   ' })), 'empty');
});

test('transcriptState: FAILED — failed', () => {
  assert.equal(transcriptState(voice({ status: 'FAILED', text: null })), 'failed');
});

test('transcriptState: неизвестный статус — none', () => {
  assert.equal(transcriptState(voice({ status: 'SOMETHING', text: 'x' })), 'none');
});

test('transcriptText: текст только при DONE с непустым текстом', () => {
  assert.equal(transcriptText(voice({ status: 'DONE', text: 'привет' })), 'привет');
  assert.equal(transcriptText(voice({ status: 'DONE', text: '' })), null);
  assert.equal(transcriptText(voice({ status: 'DONE', text: null })), null);
  assert.equal(transcriptText(voice({ status: 'PENDING', text: null })), null);
  assert.equal(transcriptText(voice({ status: 'FAILED', text: null })), null);
  assert.equal(transcriptText(voice(null)), null);
  assert.equal(transcriptText(null), null);
});

test('canRequestTranscription: сервис включён + голосовое без расшифровки — можно', () => {
  assert.equal(canRequestTranscription(voice(null), true), true);
  assert.equal(canRequestTranscription({ kind: 'VOICE' }, true), true);
});

test('canRequestTranscription: сбой — можно повторить', () => {
  assert.equal(canRequestTranscription(voice({ status: 'FAILED' }), true), true);
});

test('canRequestTranscription: в очереди/готова — нельзя', () => {
  assert.equal(canRequestTranscription(voice({ status: 'PENDING' }), true), false);
  assert.equal(canRequestTranscription(voice({ status: 'DONE', text: 'текст' }), true), false);
  assert.equal(canRequestTranscription(voice({ status: 'DONE', text: '' }), false), false);
});

test('canRequestTranscription: сервис выключен — нельзя', () => {
  assert.equal(canRequestTranscription(voice(null), false), false);
  assert.equal(canRequestTranscription(voice(null), undefined), false);
});

test('canRequestTranscription: не голосовое — нельзя', () => {
  assert.equal(canRequestTranscription({ kind: 'AUDIO', transcription: null }, true), false);
  assert.equal(canRequestTranscription({ kind: 'VIDEO_MESSAGE', transcription: null }, true), false);
  assert.equal(canRequestTranscription({ kind: 'IMAGE', transcription: null }, true), false);
  assert.equal(canRequestTranscription(null, true), false);
});