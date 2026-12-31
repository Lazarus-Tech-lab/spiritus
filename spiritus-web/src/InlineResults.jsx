import { useEffect, useRef, useState } from 'react';
import { api, errorText } from './lib/api.js';
import { appendInlineResults, tagInlineResults } from './lib/inlineQuery.js';

// #693: панель результатов inline-режима. Маунтится только при триггере «@bot запрос» и bots=true,
// сама ведёт debounce 400 мс, постраничную подгрузку (nextOffset) и превью с Bearer.

function Preview({ queryId, result }) {
  const [url, setUrl] = useState(null);
  useEffect(() => {
    if (!result.previewUrl && result.type !== 'photo' && result.type !== 'gif' && result.type !== 'sticker') return undefined;
    let dead = false;
    let created = null;
    api.inlinePreviewBlob(queryId, result.id).then((b) => {
      if (dead) return;
      created = URL.createObjectURL(b);
      setUrl(created);
    }).catch(() => {});
    return () => { dead = true; if (created) URL.revokeObjectURL(created); };
  }, [queryId, result.id, result.previewUrl, result.type]);
  return url ? <img className="inline-preview" src={url} alt="" /> : <span className="inline-preview ph" />;
}

export default function InlineResults({ botUsername, query, chatId, disabled, onPick, onClose }) {
  const [state, setState] = useState({ queryId: null, results: [], nextOffset: '', loading: true, error: null });
  const [placeholder, setPlaceholder] = useState('');
  const seq = useRef(0);

  useEffect(() => {
    api.inlineBot(botUsername).then((b) => setPlaceholder(b?.placeholder || '')).catch(() => {});
  }, [botUsername]);

  useEffect(() => {
    const my = ++seq.current;
    setState((s) => ({ ...s, loading: true, error: null }));
    const timer = setTimeout(async () => {
      try {
        const res = await api.inlineQuery({ botUsername, q: query, offset: '', chatId });
        if (my !== seq.current) return;
        setState({ queryId: res.queryId, results: tagInlineResults(res.results, res.queryId), nextOffset: res.nextOffset || '', loading: false, error: null });
      } catch (err) {
        if (my !== seq.current) return;
        setState({ queryId: null, results: [], nextOffset: '', loading: false, error: errorText(err) });
      }
    }, 400);
    return () => clearTimeout(timer);
  }, [botUsername, query, chatId]);

  const more = async () => {
    const my = seq.current;
    setState((s) => ({ ...s, loading: true }));
    try {
      const res = await api.inlineQuery({ botUsername, q: query, offset: state.nextOffset, chatId });
      if (my !== seq.current) return;
      setState((s) => ({ ...s, results: appendInlineResults(s.results, res.results, res.queryId), nextOffset: res.nextOffset || '', loading: false }));
    } catch (err) {
      if (my !== seq.current) return;
      setState((s) => ({ ...s, loading: false, error: errorText(err) }));
    }
  };

  return (
    <div className="inline-results" role="listbox" aria-label={`Результаты @${botUsername}`}>
      <div className="inline-results-head">
        <small className="muted">@{botUsername}{placeholder && !query ? ` · ${placeholder}` : ''}</small>
        <button type="button" className="icon-button" onClick={onClose} aria-label="Закрыть">×</button>
      </div>
      {state.error && <small className="alert alert-error">{state.error}</small>}
      {!state.loading && !state.error && !state.results.length && <small className="muted pad">Ничего не найдено</small>}
      <div className="inline-results-list">
        {state.results.map((r) => (
          <button
            type="button"
            role="option"
            key={r.id}
            className={`inline-result inline-${r.type}`}
            disabled={disabled}
            onClick={() => onPick(r, r.queryId)}
          >
            <Preview queryId={r.queryId} result={r} />
            <span className="inline-result-text">
              <strong>{r.title || r.fileName || r.caption || r.type}</strong>
              {r.description && <small className="muted">{r.description}</small>}
            </span>
          </button>
        ))}
      </div>
      {state.loading && <small className="muted pad">Загрузка…</small>}
      {!state.loading && state.nextOffset && (
        <button type="button" className="link-button" onClick={more}>Ещё</button>
      )}
    </div>
  );
}
