// #704: локальная проверка формы смены пароля и тексты ошибок бэка.
export const PASSWORD_MIN = 8;
export const PASSWORD_MAX = 72;

/** Возвращает текст ошибки или '' если форма валидна. */
export function validatePasswordChange(current, next, repeat) {
  if (!current) return 'Введите текущий пароль';
  if (next.length < PASSWORD_MIN || next.length > PASSWORD_MAX) {
    return `Новый пароль должен быть от ${PASSWORD_MIN} до ${PASSWORD_MAX} символов`;
  }
  if (next === current) return 'Новый пароль должен отличаться от текущего';
  if (next !== repeat) return 'Пароли не совпадают';
  return '';
}

/** Понятный текст для ошибки API смены пароля. */
export function passwordErrorText(err) {
  if (err?.code === 'err_wrong_password') return 'Неверный текущий пароль';
  if (err?.code === 'err_validation') {
    return `Новый пароль должен быть от ${PASSWORD_MIN} до ${PASSWORD_MAX} символов и отличаться от текущего`;
  }
  return err?.message || 'Не удалось сменить пароль';
}
