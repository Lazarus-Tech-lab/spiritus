import { useEffect, useMemo, useState } from 'react';
import { api } from './lib/api.js';
import { StickerImg, packsStore } from './EmojiPanel.jsx';
import {
  GIF_PACK_TITLE, isDuplicateNameError, moveItem, orderIfChanged, parseEmojis, parseList, validateEmojiForm,
} from './lib/stickerLogic.js';

// #527: раздел «Смайлики и стикеры»: свои/публичные паки, создание, редактор смайлика, порядок паков (HTML5 DnD).

const KINDS = [['EMOJI', 'Смайлики'], ['STICKER', 'Стикеры']];

/** Форма добавления/правки смайлика (EMOJI) или стикера. */
function StickerForm({ pack, sticker, existingNames, isEmoji, onSaved, onCancel }) {
  const [name, setName] = useState(sticker?.name || '');
  const [emojisText, setEmojisText] = useState((sticker?.emojis || (sticker?.emoji ? [sticker.emoji] : [])).join(' '));
  const [kwText, setKwText] = useState((sticker?.keywords || []).join(', '));
  const [file, setFile] = useState(null);
  const [errors, setErrors] = useState({});
  const [busy, setBusy] = useState(false);
  const isNew = !sticker;

  const submit = async (e) => {
    e.preventDefault();
    const emojis = parseEmojis(emojisText);
    const keywords = parseList(kwText);
    if (isEmoji) {
      const errs = validateEmojiForm({ name, emojis, keywords, file, isNew }, existingNames, sticker?.name || '');
      setErrors(errs);
      if (Object.keys(errs).length) return;
    } else if (isNew && !file) { setErrors({ file: 'Выберите файл PNG, WebP или GIF' }); return; }
    setBusy(true);
    try {
      if (isNew) await api.addSticker(pack.id, file, isEmoji ? { name, emojis, keywords } : { emojis: emojis.slice(0, 1) });
      else await api.updateSticker(pack.id, sticker.id, { name: name.trim(), emojis, keywords });
      onSaved();
    } catch (err) {
      setErrors(isDuplicateNameError(err) ? { name: 'Смайлик с таким именем уже есть в паке' } : { form: err?.message || 'Не удалось сохранить' });
    } finally {
      setBusy(false);
    }
  };

  return (
    <form className="emoji-form" onSubmit={submit}>
      {isNew && (
        <label className="field">
          <span className="field-caption">Файл (PNG, WebP, GIF)</span>
          <input type="file" accept="image/png,image/webp,image/gif" onChange={(e) => setFile(e.target.files?.[0] || null)} />
          {errors.file && <small className="field-error">{errors.file}</small>}
        </label>
      )}
      {isEmoji && (
        <label className="field">
          <span className="field-caption">Имя (2–32: буквы, цифры, _)</span>
          <input value={name} maxLength={32} onChange={(e) => setName(e.target.value)} aria-invalid={!!errors.name} />
          {errors.name && <small className="field-error">{errors.name}</small>}
        </label>
      )}
      <label className="field">
        <span className="field-caption">Эмодзи (первый — основной)</span>
        <input value={emojisText} onChange={(e) => setEmojisText(e.target.value)} placeholder="😀 😃" />
        {errors.emojis && <small className="field-error">{errors.emojis}</small>}
      </label>
      {isEmoji && (
        <label className="field">
          <span className="field-caption">Ключевые слова через запятую (до 20)</span>
          <input value={kwText} onChange={(e) => setKwText(e.target.value)} />
          {errors.keywords && <small className="field-error">{errors.keywords}</small>}
        </label>
      )}
      {errors.form && <div className="alert alert-error">{errors.form}</div>}
      <div className="row">
        <button type="submit" className="primary-button compact" disabled={busy}>{busy ? 'Сохраняем…' : 'Сохранить'}</button>
        <button type="button" className="secondary-button" onClick={onCancel}>Отмена</button>
      </div>
    </form>
  );
}

function PackEditor({ entry, selfId, onChanged, onBack, onError }) {
  const { pack } = entry;
  const isEmoji = pack.kind === 'EMOJI';
  const own = !pack.ownerId || pack.ownerId === selfId;
  const [title, setTitle] = useState(pack.title || '');
  const [isPublic, setIsPublic] = useState(!!pack.isPublic);
  const [editing, setEditing] = useState(null); // null | 'new' | sticker
  const names = useMemo(() => entry.stickers.map((s) => s.name || ''), [entry.stickers]);

  const run = async (fn) => { try { await fn(); await onChanged(); } catch (e) { onError(e?.message || 'Ошибка'); } };
  const saveMeta = (e) => { e.preventDefault(); run(() => api.updateStickerPack(pack.id, { title: title.trim(), isPublic })); };

  return (
    <div className="emoji-manager-pack">
      <button type="button" className="secondary-button" onClick={onBack}>← К списку</button>
      {own && (
        <form className="emoji-form" onSubmit={saveMeta}>
          <label className="field"><span className="field-caption">Название</span>
            <input value={title} maxLength={64} onChange={(e) => setTitle(e.target.value)} /></label>
          <label><input type="checkbox" checked={isPublic} onChange={(e) => setIsPublic(e.target.checked)} /> Публичный пак</label>
          <div className="row">
            <button type="submit" className="primary-button compact" disabled={!title.trim()}>Сохранить</button>
            <button type="button" className="danger-button" onClick={() => window.confirm('Удалить пак? Отправленные стикеры останутся.') && run(async () => { await api.deleteStickerPack(pack.id); onBack(); })}>Удалить пак</button>
          </div>
        </form>
      )}
      {!own && <h4>{pack.title}</h4>}
      <div className="sticker-grid">
        {entry.stickers.map((s) => (
          <div key={s.id} className="emoji-manager-item">
            <StickerImg packId={pack.id} sticker={s} />
            <small>{s.name || (s.emojis || [s.emoji]).join('')}</small>
            {own && (
              <span className="row">
                <button type="button" className="icon-button" title="Изменить" onClick={() => setEditing(s)}>✎</button>
                <button type="button" className="icon-button" title="Удалить" onClick={() => run(() => api.deleteSticker(pack.id, s.id))}>×</button>
              </span>
            )}
          </div>
        ))}
      </div>
      {own && !editing && <button type="button" className="secondary-button" onClick={() => setEditing('new')}>+ {isEmoji ? 'Добавить смайлик' : 'Добавить стикер'}</button>}
      {own && editing && (
        <StickerForm
          key={editing === 'new' ? 'new' : editing.id}
          pack={pack}
          sticker={editing === 'new' ? null : editing}
          existingNames={names}
          isEmoji={isEmoji}
          onCancel={() => setEditing(null)}
          onSaved={() => { setEditing(null); run(async () => {}); }}
        />
      )}
    </div>
  );
}

/** Модальное окно «Смайлики и стикеры». */
export default function EmojiManager({ selfId, onClose, onToast }) {
  const [kind, setKind] = useState('EMOJI');
  const [mine, setMine] = useState([]);
  const [pub, setPub] = useState([]);
  const [open, setOpen] = useState(null); // packId
  const [newTitle, setNewTitle] = useState('');
  const [dragFrom, setDragFrom] = useState(null);
  const [loading, setLoading] = useState(true);

  const reload = async (k = kind) => {
    packsStore.invalidate();
    try {
      const [m, p] = await Promise.all([packsStore.load(k, { force: true }), api.listStickerPacks({ kind: k })]);
      setMine(m.filter((e) => e.pack.title !== GIF_PACK_TITLE));
      setPub(p);
    } catch (e) { onToast?.(e?.message || 'Не удалось загрузить паки'); } finally { setLoading(false); }
  };
  useEffect(() => { setLoading(true); setOpen(null); reload(kind); /* eslint-disable-next-line react-hooks/exhaustive-deps */ }, [kind]);

  const mineIds = useMemo(() => new Set(mine.map((e) => e.pack.id)), [mine]);
  const catalog = pub.filter((p) => !mineIds.has(p.id));

  const create = async (e) => {
    e.preventDefault();
    if (!newTitle.trim()) return;
    try {
      const p = await api.createStickerPack({ title: newTitle.trim(), isPublic: false, kind });
      setNewTitle('');
      await reload();
      setOpen(p.id);
    } catch (err) { onToast?.(err?.message || 'Не удалось создать пак'); }
  };

  // Перетаскивание: локально переставляем, на drop шлём порядок; при ошибке — перечитываем.
  const onDrop = async (to) => {
    const from = dragFrom;
    setDragFrom(null);
    if (from === null) return;
    const next = moveItem(mine, from, to);
    const ids = orderIfChanged(mine.map((e) => e.pack), next.map((e) => e.pack));
    if (!ids) return;
    setMine(next);
    try {
      await api.reorderStickerPacks(kind, ids);
      packsStore.invalidate();
    } catch (err) { onToast?.(err?.message || 'Не удалось сохранить порядок'); reload(); }
  };

  const toggleInstall = async (id, install) => {
    try { await (install ? api.installStickerPack(id) : api.uninstallStickerPack(id)); await reload(); } catch (err) { onToast?.(err?.message || 'Ошибка'); }
  };

  const openEntry = mine.find((e) => e.pack.id === open);

  return (
    <div className="modal-backdrop" onClick={onClose}>
      <div className="modal emoji-manager" onClick={(e) => e.stopPropagation()}>
        <div className="modal-header">
          <h2>Смайлики и стикеры</h2>
          <button type="button" className="icon-button" onClick={onClose} aria-label="Закрыть">×</button>
        </div>
        <div className="emoji-panel-head">
          {KINDS.map(([k, label]) => (
            <button type="button" key={k} className={`emoji-tab${kind === k ? ' active' : ''}`} onClick={() => setKind(k)}>{label}</button>
          ))}
        </div>
        {loading && <p className="muted center">Загружаем…</p>}
        {openEntry ? (
          <PackEditor key={openEntry.pack.id} entry={{ ...openEntry, pack: { kind, ...openEntry.pack } }} selfId={selfId}
            onChanged={() => reload()} onBack={() => { setOpen(null); reload(); }} onError={(m) => onToast?.(m)} />
        ) : (
          <>
            <h4>Мои паки <small className="muted">(перетащите, чтобы изменить порядок)</small></h4>
            <ul className="emoji-manager-list">
              {mine.map((e, i) => (
                <li key={e.pack.id} draggable
                  className={dragFrom === i ? 'dragging' : ''}
                  onDragStart={() => setDragFrom(i)}
                  onDragOver={(ev) => ev.preventDefault()}
                  onDrop={() => onDrop(i)}
                  onDragEnd={() => setDragFrom(null)}>
                  <span className="drag-handle" aria-hidden>⋮⋮</span>
                  <button type="button" className="link-button" onClick={() => setOpen(e.pack.id)}>{e.pack.title} ({e.stickers.length})</button>
                  {e.pack.ownerId !== selfId && <button type="button" className="secondary-button" onClick={() => toggleInstall(e.pack.id, false)}>Убрать</button>}
                </li>
              ))}
              {!loading && !mine.length && <li className="muted">Нет паков</li>}
            </ul>
            <form className="row" onSubmit={create}>
              <input value={newTitle} maxLength={64} placeholder="Название нового пака" onChange={(e) => setNewTitle(e.target.value)} />
              <button type="submit" className="primary-button compact" disabled={!newTitle.trim()}>Создать</button>
            </form>
            <h4>Публичные паки</h4>
            <ul className="emoji-manager-list">
              {catalog.map((p) => (
                <li key={p.id}>
                  <span>{p.title}</span>
                  <button type="button" className="secondary-button" onClick={() => toggleInstall(p.id, true)}>Добавить</button>
                </li>
              ))}
              {!loading && !catalog.length && <li className="muted">Нет новых публичных паков</li>}
            </ul>
          </>
        )}
      </div>
    </div>
  );
}
