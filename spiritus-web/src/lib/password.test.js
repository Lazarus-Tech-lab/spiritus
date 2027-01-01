import test from 'node:test';
import assert from 'node:assert/strict';
import { validatePasswordChange, passwordErrorText } from './password.js';

test('validatePasswordChange', () => {
  assert.equal(validatePasswordChange('', 'abcdefgh', 'abcdefgh'), 'Введите текущий пароль');
  assert.match(validatePasswordChange('old', 'short', 'short'), /от 8 до 72/);
  assert.match(validatePasswordChange('old', 'x'.repeat(73), 'x'.repeat(73)), /от 8 до 72/);
  assert.match(validatePasswordChange('abcdefgh', 'abcdefgh', 'abcdefgh'), /отличаться/);
  assert.equal(validatePasswordChange('old', 'abcdefgh', 'abcdefgi'), 'Пароли не совпадают');
  assert.equal(validatePasswordChange('old', 'abcdefgh', 'abcdefgh'), '');
});

test('passwordErrorText', () => {
  assert.equal(passwordErrorText({ code: 'err_wrong_password' }), 'Неверный текущий пароль');
  assert.match(passwordErrorText({ code: 'err_validation' }), /от 8 до 72/);
  assert.equal(passwordErrorText({ message: 'boom' }), 'boom');
});
