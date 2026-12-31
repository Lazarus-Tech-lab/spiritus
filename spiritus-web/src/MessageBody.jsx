import { useMemo, useState } from 'react';
import { parseTextStyles, segmentText, safeUrl } from './lib/textStyles.js';
import { withCustomEmoji } from './CustomEmoji.jsx';
import { parseBotLink } from './lib/botLink.js';

// Тело сообщения со стилями (#148/#159, паритет с Android MessageBodyText): жирный, курсив,
// подчёркнутый, зачёркнутый, моно, блок кода, спойлер (скрыт до клика), цитаты, ссылки, хэштеги.
export default function MessageBody({ body, raw = false, onHashtag, onBotLink }) {
  const [revealed, setRevealed] = useState(false);
  const parsed = useMemo(() => (raw ? null : parseTextStyles(body)), [body, raw]);
  // #318: присланный с Android фон чата — в вебе только подпись (применять фон веб не умеет).
  if (body && body.startsWith('spiritus-bg:v1:')) return <span className="message-body">🎨 Фон чата</span>;
  if (raw) return <span className="message-body">{body}</span>;
  if (!parsed) return <span className="message-body">{withCustomEmoji(body)}</span>;

  const quoteCuts = parsed.quotes.flatMap((q) => [q.start, q.end]);
  const segs = segmentText(parsed, quoteCuts);
  const inQuote = (seg) => parsed.quotes.some((q) => seg.start >= q.start && seg.end <= q.end);

  const renderSeg = (seg, key) => {
    const k = seg.kinds;
    let node = seg.text;
    if (k.has('PRE')) return <pre key={key} className="md-pre"><code>{node}</code></pre>;
    if (k.has('CODE')) node = <code className="md-code">{node}</code>;
    else node = withCustomEmoji(node, key); // #319: свои смайлики (в коде — как есть)
    if (k.has('BOLD')) node = <strong>{node}</strong>;
    if (k.has('ITALIC')) node = <em>{node}</em>;
    if (k.has('UNDERLINE')) node = <u>{node}</u>;
    if (k.has('STRIKE')) node = <s>{node}</s>;
    const botLink = seg.link && onBotLink ? parseBotLink(seg.link, window.location.host) : null;
    if (botLink) {
      // #693: ссылка на бота открывается внутри приложения
      node = <a href={seg.link} onClick={(e) => { e.preventDefault(); onBotLink(botLink); }}>{node}</a>;
    } else if (seg.link) {
      const href = safeUrl(seg.link);
      if (href) node = <a href={href} target="_blank" rel="noopener noreferrer nofollow">{node}</a>;
    } else if (seg.hashtag && onHashtag) {
      node = (
        <button type="button" className="md-hashtag" onClick={() => onHashtag(seg.hashtag)}>{node}</button>
      );
    }
    if (k.has('SPOILER')) {
      node = (
        <span
          className={`md-spoiler ${revealed ? 'revealed' : ''}`}
          onClick={() => setRevealed(true)}
          role={revealed ? undefined : 'button'}
          title={revealed ? undefined : 'Показать'}
        >
          {node}
        </span>
      );
    }
    return <span key={key}>{node}</span>;
  };

  // Сегменты цитат собираем в блоки, остальное — как есть.
  const blocks = [];
  for (const seg of segs) {
    const quote = inQuote(seg);
    const last = blocks[blocks.length - 1];
    if (last && last.quote === quote) last.segs.push(seg);
    else blocks.push({ quote, segs: [seg] });
  }
  return (
    <span className="message-body">
      {blocks.map((b, bi) =>
        b.quote ? (
          <blockquote key={bi} className="md-quote">
            {b.segs.map((s, si) => renderSeg({ ...s, text: si === b.segs.length - 1 ? s.text.replace(/\n$/, '') : s.text }, si))}
          </blockquote>
        ) : (
          b.segs.map((s, si) => renderSeg(s, `${bi}-${si}`))
        ),
      )}
    </span>
  );
}
