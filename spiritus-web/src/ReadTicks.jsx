import { TICK_READ } from './lib/receipts.js';

/** #632: одна галочка — отправлено, две — прочитано. */
export default function ReadTicks({ state, className = '' }) {
  if (!state) return null;
  const read = state === TICK_READ;
  const label = read ? 'Прочитано' : 'Отправлено';
  return (
    <span
      className={`read-ticks ${read ? 'read-ticks--read' : 'read-ticks--sent'} ${className}`.trim()}
      role="img"
      aria-label={label}
      title={label}
    >
      {read ? '✓✓' : '✓'}
    </span>
  );
}
