import test from 'node:test';
import assert from 'node:assert/strict';
import { pastedFiles } from './pasteFiles.js';

test('clipboardData.files — файлы из буфера', () => {
  const png = { name: 'shot.png' };
  assert.deepEqual(pastedFiles({ files: [png] }), [png]);
  assert.deepEqual(pastedFiles({ files: [] }), []);
});

test('fallback на clipboardData.items для kind=file', () => {
  const shot = { name: 'clip.png' };
  const data = {
    files: [],
    items: [
      { kind: 'string', getAsFile: () => null },
      { kind: 'file', getAsFile: () => shot },
      { kind: 'file', getAsFile: () => null },
    ],
  };
  assert.deepEqual(pastedFiles(data), [shot]);
  assert.deepEqual(pastedFiles(null), []);
});
