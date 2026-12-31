import test from 'node:test';
import assert from 'node:assert/strict';
import { soundEnabled } from './sound.js';

test('звук включён, если чат не отключил его', () => {
  assert.equal(soundEnabled(true), true);
  assert.equal(soundEnabled(undefined), true);
  assert.equal(soundEnabled(null), true);
});

test('notifySound=false выключает звук чата', () => {
  assert.equal(soundEnabled(false), false);
});
