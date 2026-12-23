import { useState } from 'react';
import { api, errorText } from './lib/api.js';

// #327: проценты в сумме 100 (наибольшие остатки) — как на Android.
function percents(votes) {
  const total = votes.reduce((a, b) => a + b, 0);
  if (!total) return votes.map(() => 0);
  const exact = votes.map((v) => (v * 100) / total);
  const out = exact.map((x) => Math.floor(x));
  let rest = 100 - out.reduce((a, b) => a + b, 0);
  exact.map((x, i) => [x - Math.floor(x), i]).sort((a, b) => b[0] - a[0])
    .forEach(([, i]) => { if (rest > 0 && votes[i] > 0) { out[i] += 1; rest -= 1; } });
  return out;
}

/**
 * #327: опрос / список задач в сообщении. Опрос: до голоса — варианты (один ответ — голос по клику, несколько —
 * галочки и «Голосовать»), после — проценты. Список: пункты с галочками.
 */
export default function Poll({ chatId, message, onUpdated, onError }) {
  const poll = message.poll;
  const [draft, setDraft] = useState([]);
  const checklist = poll.kind === 'CHECKLIST';
  const voted = poll.options.some((o) => o.chosen);
  const results = !checklist && (voted || poll.closed);
  const pct = percents(poll.options.map((o) => o.votes));
  const base = `/api/chats/${chatId}/messages/${message.id}/poll`;

  const run = async (fn) => {
    try { onUpdated(await fn()); } catch (err) { onError(errorText(err)); }
  };
  const vote = (ids) => run(() => api.put(`${base}/votes`, { optionIds: ids }));
  const toggle = (id) => run(() => api.post(`${base}/options/${id}/toggle`));

  const title = checklist ? 'Список задач' : poll.closed ? 'Итоги опроса' : poll.anonymous ? 'Анонимный опрос' : 'Открытый опрос';
  return (
    <div className="poll">
      <div className="poll-kind">{title}</div>
      <div className="poll-question">{poll.question}</div>
      {poll.options.map((o, i) => {
        if (checklist) {
          return (
            <label key={o.id} className={`poll-row${o.doneBy ? ' poll-done' : ''}`}>
              <input type="checkbox" checked={!!o.doneBy} disabled={poll.closed} onChange={() => toggle(o.id)} /> {o.text}
            </label>
          );
        }
        if (results) {
          return (
            <div key={o.id} className="poll-row poll-result">
              <span className="poll-pct">{pct[i]}%</span> {o.text} {o.chosen ? '✓' : ''}
              <div className="poll-bar" style={{ width: `${pct[i]}%` }} />
            </div>
          );
        }
        return poll.multiple ? (
          <label key={o.id} className="poll-row">
            <input type="checkbox" checked={draft.includes(o.id)}
                   onChange={() => setDraft((d) => (d.includes(o.id) ? d.filter((x) => x !== o.id) : [...d, o.id]))} /> {o.text}
          </label>
        ) : (
          <button key={o.id} type="button" className="poll-row poll-option" onClick={() => vote([o.id])}>{o.text}</button>
        );
      })}
      <div className="poll-footer">
        {checklist ? `Выполнено ${poll.options.filter((o) => o.doneBy).length} из ${poll.options.length}` : `Голосов: ${poll.voters}`}
        {!checklist && !results && poll.multiple && (
          <button type="button" className="primary-button compact" disabled={!draft.length} onClick={() => vote(draft)}>Голосовать</button>
        )}
        {!checklist && voted && !poll.closed && (
          <button type="button" className="link-button" onClick={() => vote([])}>Отозвать голос</button>
        )}
      </div>
    </div>
  );
}
