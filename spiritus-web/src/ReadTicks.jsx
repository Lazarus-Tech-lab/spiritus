import { TICK_READ } from './lib/receipts.js';

/** #632/#643: одна галочка — отправлено, две — прочитано. Плотный вид как в Telegram. */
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
      <svg
        width="16"
        height="11"
        viewBox="0 0 17 12"
        fill="none"
        stroke="currentColor"
        strokeWidth="1.6"
        strokeLinecap="round"
        strokeLinejoin="round"
        aria-hidden="true"
      >
        <path d="M1.5 6.5l3.3 3.3L11 2.5" />
        {read && <path d="M6.7 6.5l3.3 3.3L16.2 2.5" />}
      </svg>
    </span>
  );
}