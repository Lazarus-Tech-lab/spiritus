// Порт Android core/TextStyles.kt + core/Hashtags.kt (#148, #157, #159) — тот же синтаксис,
// индексы span'ов — по тексту без маркеров (plain). Менять синхронно с Android.

// Экранирование (#159, #735): `\` + символ набора — символ буквально; перед другим символом `\` остаётся.
const ESCAPABLE = '\\*_~|`[]()<>-#';
const isLetterOrDigit = (ch) => ch !== undefined && /[\p{L}\p{N}]/u.test(ch);
const isWhitespace = (ch) => ch !== undefined && /\s/.test(ch);
const looksLikeLang = (t) => t.length >= 1 && t.length <= 20 && /^[\p{L}\p{N}+#_-]+$/u.test(t);

export function parseTextStyles(src0) {
  const src = String(src0 ?? '').replace(/\r\n/g, '\n').replace(/\r/g, '\n');
  let plain = '';
  const spans = [];
  const quotes = [];
  const stack = [];
  let quoteStart = -1;
  let i = 0;

  const closeTop = (kind) => {
    const top = stack[stack.length - 1];
    if (!top || top.kind !== kind) return false;
    stack.pop();
    if (plain.length > top.start) spans.push({ start: top.start, end: plain.length, kind });
    return true;
  };
  const closeAllInline = () => {
    while (stack.length) {
      const top = stack.pop();
      if (plain.length > top.start) spans.push({ start: top.start, end: plain.length, kind: top.kind });
    }
  };
  const endQuoteLine = () => {
    if (quoteStart >= 0) {
      const last = quotes[quotes.length - 1];
      if (last && last.end === quoteStart) last.end = plain.length;
      else quotes.push({ start: quoteStart, end: plain.length });
      quoteStart = -1;
    }
  };
  const lineStart = (pos) => pos === 0 || src[pos - 1] === '\n';

  while (i < src.length) {
    const c = src[i];
    if (c === '\n') { closeAllInline(); plain += '\n'; endQuoteLine(); i++; continue; }
    if (c === '\\' && i + 1 < src.length && ESCAPABLE.includes(src[i + 1])) { plain += src[i + 1]; i += 2; continue; }
    if (lineStart(i) && c === '>') {
      if (quoteStart < 0) quoteStart = plain.length;
      i++;
      if (src[i] === ' ') i++;
      continue;
    }
    if (src.startsWith('```', i)) {
      endQuoteLine(); closeAllInline();
      const close = src.indexOf('```', i + 3);
      const body = close < 0 ? src.slice(i + 3) : src.slice(i + 3, close);
      const nl = body.indexOf('\n');
      const hasLang = nl > 0 && looksLikeLang(body.slice(0, nl));
      // «```\nкод»: перевод строки сразу после ``` — не часть кода (как на Android).
      const content = (hasLang ? body.slice(nl + 1) : body.startsWith('\n') ? body.slice(1) : body).replace(/\n+$/, '');
      const start = plain.length;
      plain += content;
      if (plain.length > start) spans.push({ start, end: plain.length, kind: 'PRE', lang: hasLang ? body.slice(0, nl).trim() : null });
      i = close < 0 ? src.length : close + 3;
      continue;
    }
    if (c === '`') {
      const close = src.indexOf('`', i + 1);
      if (close > i + 1) {
        const start = plain.length;
        plain += src.slice(i + 1, close);
        spans.push({ start, end: plain.length, kind: 'CODE' });
        i = close + 1;
        continue;
      }
    }
    if (src.startsWith('</u>', i)) { if (!closeTop('UNDERLINE')) plain += '</u>'; i += 4; continue; }
    let open = null;
    if (src.startsWith('**', i)) open = ['BOLD', 2];
    else if (src.startsWith('__', i)) open = ['ITALIC', 2];
    else if (src.startsWith('~~', i)) open = ['STRIKE', 2];
    else if (src.startsWith('||', i)) open = ['SPOILER', 2];
    else if (src.startsWith('<u>', i)) open = ['UNDERLINE', 3];
    else if (src.startsWith('--', i)) open = ['UNDERLINE', 2];
    if (open) {
      const [kind, len] = open;
      const next = src[i + len];
      const isDash = src[i] === '-';
      if (stack.length && stack[stack.length - 1].kind === kind) closeTop(kind);
      else if (isDash && !(next !== undefined && isLetterOrDigit(next) && (i === 0 || !isLetterOrDigit(src[i - 1])))) plain += src.slice(i, i + len);
      else if (next === undefined || isWhitespace(next)) plain += src.slice(i, i + len);
      else stack.push({ start: plain.length, kind });
      i += len;
      continue;
    }
    if (c === '[') {
      const cb = src.indexOf(']', i + 1);
      if (cb > i + 1 && src[cb + 1] === '(') {
        const cp = src.indexOf(')', cb + 2);
        const text = src.slice(i + 1, cb);
        if (cp > cb + 2 && !text.includes('\n')) {
          const url = src.slice(cb + 2, cp).trim();
          if (url) {
            const start = plain.length;
            plain += text;
            spans.push({ start, end: plain.length, kind: 'LINK', url });
            i = cp + 1;
            continue;
          }
        }
      }
    }
    if ((src.startsWith('http://', i) || src.startsWith('https://', i) || src.startsWith('spiritus://bot/', i)) && (i === 0 || !isLetterOrDigit(src[i - 1]))) {
      let j = i;
      while (j < src.length && !isWhitespace(src[j]) && !'<>"\''.includes(src[j])) j++;
      while (j > i && '.,;:!?'.includes(src[j - 1])) j--;
      if (j > i + 7 || (src.startsWith('spiritus://bot/', i) && j > i + 15)) { // #693: spiritus://bot/…
        const start = plain.length;
        plain += src.slice(i, j);
        spans.push({ start, end: plain.length, kind: 'LINK', url: plain.slice(start) });
        i = j;
        continue;
      }
    }
    plain += c;
    i++;
  }
  endQuoteLine();
  closeAllInline();
  return { plain, spans, quotes };
}

export const stripTextStyles = (src) => parseTextStyles(src).plain;

const HASHTAG_RE = /(?<![\p{L}\p{N}_&#])#([\p{L}\p{N}_]{2,64})/gu;

/** #157: хэштеги в plain, кроме попавших в код и ссылки. */
export function findHashtags(plain, spans = []) {
  const excluded = spans.filter((s) => s.kind === 'CODE' || s.kind === 'PRE' || s.kind === 'LINK');
  const out = [];
  for (const m of plain.matchAll(HASHTAG_RE)) {
    const start = m.index;
    const end = start + m[0].length;
    if (excluded.some((s) => (start >= s.start && start < s.end) || (end - 1 >= s.start && end - 1 < s.end))) continue;
    out.push({ start, end, tag: m[0] });
  }
  return out;
}

/** Только http(s) и mailto — javascript: и прочее в ссылку не превращаем. */
export function safeUrl(url) {
  const u = String(url || '').trim();
  if (/^(https?:\/\/|mailto:)/i.test(u)) return u;
  if (/^[\w.-]+\.[a-z]{2,}(\/|$)/i.test(u)) return `https://${u}`;
  return null;
}

/**
 * Разбить plain на сегменты с набором стилей (для рендера): границы — края span'ов и хэштегов.
 * Возвращает [{ text, start, end, kinds:Set, link, hashtag }].
 */
export function segmentText(parsed, extraCuts = []) {
  const { plain, spans } = parsed;
  const tags = findHashtags(plain, spans);
  const cuts = new Set([0, plain.length, ...extraCuts]);
  for (const s of spans) { cuts.add(s.start); cuts.add(s.end); }
  for (const t of tags) { cuts.add(t.start); cuts.add(t.end); }
  const points = [...cuts].sort((a, b) => a - b);
  const segs = [];
  for (let k = 0; k + 1 < points.length; k++) {
    const a = points[k], b = points[k + 1];
    if (b <= a) continue;
    const active = spans.filter((s) => s.start <= a && s.end >= b);
    const link = active.find((s) => s.kind === 'LINK');
    const tag = tags.find((t) => t.start <= a && t.end >= b);
    segs.push({ text: plain.slice(a, b), start: a, end: b, kinds: new Set(active.map((s) => s.kind)), link: link?.url ?? null, hashtag: tag?.tag ?? null });
  }
  return segs;
}
