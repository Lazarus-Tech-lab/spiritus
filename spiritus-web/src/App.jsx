import { useCallback, useEffect, useLayoutEffect, useMemo, useRef, useState } from 'react';
import MessageBody from './MessageBody.jsx';
import Icon from './Icon.jsx';
import Poll from './Poll.jsx';
import InviteCard from './InviteCard.jsx';
import JoinScreen from './JoinScreen.jsx';
import { parseJoinToken, rememberPendingJoin, readPendingJoin, clearPendingJoin } from './lib/joinLink.js';
import { customEmojiFallback } from './CustomEmoji.jsx';
import { stripTextStyles } from './lib/textStyles.js';
import { api, errorText } from './lib/api.js';
import { SAVED_CHAT_TITLE, channelAvatar, displayChatTitle, isSavedChat } from './lib/chatView.js';
import EmojiPanel, { useEmojiData } from './EmojiPanel.jsx';
import { withTone } from './lib/emojiSearch.js';
import { autoReplaceRanges, customEmojiToken, isSpaceTyped, rank as rankEmoji, triggerBeforeCursor } from './lib/emojiSuggest.js';
import { loadEmojiPrefs, loadRecents, pushRecent, saveEmojiPref, loadStickerRecents, loadStickerFavorites, pushStickerRecent } from './lib/emojiPrefs.js';
import StickerSuggest from './StickerSuggest.jsx';
import EmojiManager from './EmojiManager.jsx';
import SessionsManager from './SessionsManager.jsx';
import ChangePasswordForm from './ChangePasswordForm.jsx';
import ProfilePhotos from './ProfilePhotos.jsx';
import { pairOf } from './lib/stickerLogic.js';
import { typingLabel, TYPING_SEND_INTERVAL_MS, TYPING_TTL_MS } from './lib/typing.js';
import { THEME_MODES, THEME_MODE_LABELS, FONT_SIZES, FONT_SIZE_LABELS, resolveTheme, themeColorFor, fontScaleOf, readThemeMode, writeThemeMode, readFontSize, writeFontSize } from './lib/theme.js';
import VoiceMessage from './VoiceMessage.jsx';
import VoiceRecorderUI from './VoiceRecorderUI.jsx';
import { encodeWaveform } from './lib/voiceRecorder.js';
import VideoMessage from './VideoMessage.jsx';
import VideoRecorderUI from './VideoRecorderUI.jsx';
import { clampDurationSec, videoMessageFileName } from './lib/videoRecorder.js';
import { NO_FOLDER, FOLDER_LIMIT, FOLDER_TITLE_MAX, sortFolders, filterChatsByFolder, ensureSelectionAlive, normalizeFolderTitle } from './lib/folders.js';
import { DEFAULT_ANGLE, MAX_BLUR_PX, PRESET_COLORS, PRESET_GRADIENTS, backgroundStyle, hexToCss, parseBackgroundSpec, resolveChatBackground, specToString } from './lib/backgroundSpec.js';
import ForumTopics from './ForumTopics.jsx';
import { InlineButtons, ReplyKeyboard } from './BotKeyboard.jsx';
import BotCommands from './BotCommands.jsx';
import BotStartCard from './BotStartCard.jsx';
import InlineResults from './InlineResults.jsx';
import { botPresence, isBotUser, isSystemUser } from './lib/botUi.js';
import { activeReplyMarkup, callbackOutcome, filterCommands, formatCommand, commandTrigger } from './lib/botMarkup.js';
import { parseBotPath, rememberPendingBot, readPendingBot, clearPendingBot, startText } from './lib/botLink.js';
import { parseInlineTrigger, inlineText } from './lib/inlineQuery.js';
import { safeUrl } from './lib/textStyles.js';
import { participantLabel, reasonFor } from './lib/restrictions.js';
import { canPostInTopic, topicIdForSend, topicQuery } from './lib/topics.js';
import { applyOverride, applyOverridesToChat, overridesMap } from './lib/contactOverrides.js';
import StickerImage from './StickerImage.jsx';
import LinkPreviewCard, { isOpenableWebUrl } from './LinkPreviewCard.jsx';
import ImageLightbox from './ImageLightbox.jsx';
import { attachmentsPreviewText, hasSticker, imageGridItems, isBareSticker, isStickerAttachment } from './lib/mediaPreview.js';
import ReadTicks from './ReadTicks.jsx';
import { bubbleTicks, chatListTicks } from './lib/receipts.js';
import { pastedFiles } from './lib/pasteFiles.js';
import { initSounds, playSound } from './lib/sound.js';
import { currentAppVersion, reportVersionIfChanged } from './lib/appVersion.js';
import ReleaseNotesToggle from './ReleaseNotesToggle.jsx';

// Клиент по контракту бэка (spiritus.md / web DTO):
//  - Поиск собеседника — GET /api/users/search?q= (префикс @username, без учёта
//    регистра, до 20, без себя; #633 — единственный способ добавить пользователя).
//  - Аватар GROUP/CHANNEL — chat.avatarUrl → /api/public/chats/{chatId}/avatar.
//  - Профиль обогащён: avatarUrl (публичный /api/public/avatars/{id}), statusText,
//    online (Redis presence, TTL 90 с + SSE-heartbeat 30 с), lastSeenAt (пишется
//    при отключении последней SSE-подписки). Те же поля приходят в participants чатов.
//  - Сообщение — только с непустым body; вложения сначала грузятся POST /api/attachments,
//    потом их id уходят в POST .../messages как attachmentIds.
//  - SSE шлёт только notification.created; тело сообщения оттуда не достать,
//    поэтому по событию перечитываем историю (after=...) и список чатов.

const MAX_ATTACHMENT_BYTES = 10 * 1024 * 1024;
const PAGE_LIMIT = 50;

function formatTime(iso) {
  if (!iso) return '';
  return new Intl.DateTimeFormat('ru-RU', { hour: '2-digit', minute: '2-digit' }).format(new Date(iso));
}

function formatListTime(iso) {
  if (!iso) return '';
  const d = new Date(iso);
  const now = new Date();
  const sameDay = d.toDateString() === now.toDateString();
  if (sameDay) return formatTime(iso);
  const yesterday = new Date(now);
  yesterday.setDate(now.getDate() - 1);
  if (d.toDateString() === yesterday.toDateString()) return 'Вчера';
  return new Intl.DateTimeFormat('ru-RU', { day: '2-digit', month: '2-digit', year: '2-digit' }).format(d);
}

function formatDayLabel(iso) {
  const d = new Date(iso);
  const now = new Date();
  if (d.toDateString() === now.toDateString()) return 'Сегодня';
  const yesterday = new Date(now);
  yesterday.setDate(now.getDate() - 1);
  if (d.toDateString() === yesterday.toDateString()) return 'Вчера';
  return new Intl.DateTimeFormat('ru-RU', { day: 'numeric', month: 'long' }).format(d);
}

function dayKey(iso) {
  return new Date(iso).toDateString();
}

function initials(name) {
  const parts = String(name || '?')
    .trim()
    .split(/\s+/)
    .filter(Boolean)
    .slice(0, 2)
    .map((p) => p[0].toUpperCase());
  return parts.join('') || '?';
}

function shortId(id) {
  return id ? `${id.slice(0, 8)}…` : '???';
}

function userLabel(user, userId) {
  if (user) return user.displayName || user.username || shortId(userId);
  return shortId(userId);
}

function chatTitle(chat, meId, usersById) {
  // #633: SELF — «Избранное», GROUP/CHANNEL — название чата; личные — по участнику.
  const own = displayChatTitle(chat);
  if (own) return own;
  const other = otherParticipant(chat, meId);
  if (!other) return 'Личный чат';
  // ParticipantResponse уже обогащён профилем — предпочитаем его, кэш как запасной.
  const cached = usersById[other.userId];
  return other.displayName || cached?.displayName || other.username || cached?.username || shortId(other.userId);
}

function otherParticipant(chat, meId) {
  if (!chat || ['GROUP', 'CHANNEL', 'SELF'].includes(chat.type)) return null;
  return (chat.participants || []).find((p) => p.userId !== meId) || null;
}

/** Нормализация ParticipantResponse к форме профиля (UserResponse-подобной). */
function participantProfile(p) {
  if (!p?.userId) return null;
  return {
    id: p.userId,
    username: p.username || null,
    displayName: p.displayName || null,
    avatarUrl: p.avatarUrl || null,
    statusText: p.statusText || null,
    online: Boolean(p.online),
    lastSeenAt: p.lastSeenAt || null,
    nowPlaying: p.nowPlaying || null,
  };
}

/** Профиль второго участника DIRECT: свежее из ответа чата поверх кэша. */
function otherProfile(chat, meId, usersById) {
  const other = otherParticipant(chat, meId);
  if (!other) return null;
  const cached = usersById[other.userId] || {};
  return {
    ...cached,
    ...participantProfile(other),
    // #548: версия аватара override'а (из участника) приоритетнее кэшированной — сброс кэша браузера.
    updatedAt: other.updatedAt || cached.updatedAt || null,
  };
}

/**
 * #633: источник аватарки для списка чатов и шапки. У DIRECT/SECRET — профиль
 * собеседника, у GROUP/CHANNEL — аватарка самого чата, у SELF — закладка (см. Avatar).
 */
function chatAvatarProfile(chat, meId, usersById) {
  if (!chat || isSavedChat(chat)) return null;
  return channelAvatar(chat) || otherProfile(chat, meId, usersById);
}

/** #539: имена печатающих по id — участники чата первичны, кэш профилей — запасной путь. */
function typingNamesOf(chat, ids, usersById) {
  const participants = chat?.participants || [];
  return ids.map((id) => {
    const p = participants.find((x) => x.userId === id);
    const cached = usersById[id];
    return (p && (p.displayName || p.username)) || (cached && (cached.displayName || cached.username)) || null;
  });
}

function avatarSrc(profile, versionBump = '') {
  if (!profile?.avatarUrl) return null;
  const version = profile.updatedAt || versionBump || '';
  if (!version) return profile.avatarUrl;
  const sep = profile.avatarUrl.includes('?') ? '&' : '?';
  return `${profile.avatarUrl}${sep}v=${encodeURIComponent(version)}`;
}

function formatLastSeen(iso) {
  if (!iso) return '';
  const d = new Date(iso);
  const now = new Date();
  const time = formatTime(iso);
  if (d.toDateString() === now.toDateString()) return `сегодня в ${time}`;
  const yesterday = new Date(now);
  yesterday.setDate(now.getDate() - 1);
  if (d.toDateString() === yesterday.toDateString()) return `вчера в ${time}`;
  const day = new Intl.DateTimeFormat('ru-RU', { day: 'numeric', month: 'short' }).format(d);
  return `${day} в ${time}`;
}

// #693: значок «бот» / галочка служебного у имени (kind приходит только от сервера с ботами).
function botBadge(profile) {
  if (isSystemUser(profile)) return <span className="bot-badge system" title="Служебный аккаунт">✓</span>;
  if (isBotUser(profile)) return <span className="bot-badge" title="Бот">бот</span>;
  return null;
}

function presenceText(profile) {
  if (!profile) return '';
  const bp = botPresence(profile); // #693: у ботов нет «был в сети»
  if (bp) return bp;
  if (profile.nowPlaying) return `🎵 ${profile.nowPlaying}`;
  if (profile.online) return 'в сети';
  if (profile.lastSeenAt) return `был(а) ${formatLastSeen(profile.lastSeenAt)}`;
  return 'не в сети';
}

function Avatar({ profile, name, sizeClass = '', versionBump = '', showPresence = false, icon = null }) {
  const [imgError, setImgError] = useState(false);
  const src = avatarSrc(profile, versionBump);
  useEffect(() => {
    setImgError(false);
  }, [src]);
  const label = name || userLabel(profile, profile?.id);
  const saved = icon === 'bookmark';
  return (
    <span className={`avatar ${sizeClass} ${saved ? 'avatar-bookmark' : ''}`} title={saved ? SAVED_CHAT_TITLE : undefined}>
      {saved ? (
        <Icon name="bookmark" size={24} />
      ) : src && !imgError ? (
        <img className="avatar-img" src={src} alt="" onError={() => setImgError(true)} />
      ) : (
        initials(label)
      )}
      {showPresence && profile && (
        <span
          className={`presence-dot ${profile.online ? 'online' : ''}`}
          title={presenceText(profile)}
        />
      )}
    </span>
  );
}

function UserSearchList({ users, onPick, disabledIds }) {
  if (!users?.length) return null;
  return (
    <div className="search-results">
      {users.map((u) => {
        const picked = disabledIds?.has(u.id);
        return (
          <button
            type="button"
            key={u.id}
            className="found-user search-result"
            onClick={() => onPick(u)}
            disabled={picked}
          >
            <Avatar profile={u} showPresence />
            <span className="search-result-text">
              <strong>{userLabel(u, u.id)}{picked ? ' · добавлен' : ''}</strong>
              <small>@{u.username}{presenceText(u) ? ` · ${presenceText(u)}` : ''}</small>
              {u.statusText && <small className="status-line">«{u.statusText}»</small>}
            </span>
          </button>
        );
      })}
    </div>
  );
}

function lastMessagePreview(chat) {
  const msg = chat?.lastMessage;
  if (!msg) return 'Нет сообщений';
  if (msg.deleted) return 'Сообщение удалено';
  // #148: превью без разметки (в SECRET тело — шифротекст, его не трогаем).
  if (msg.body) return msg.nonce ? msg.body : customEmojiFallback(stripTextStyles(msg.body)); // #319: смайлик — его эмодзи
  if (hasSticker(msg)) return 'Стикер';
  // #631: «Медиа +N» вместо имени только первого файла.
  if (msg.attachments?.length) {
    return attachmentsPreviewText(msg.attachments, (a) => `Вложение: ${a.fileName || 'файл'}`);
  }
  return '';
}

/** #538: подпись вида первого вложения («Фото», «Голосовое»…) — для цитат ответа и закреплённой полосы. */
function attachmentKindLabel(kind, contentType) {
  switch ((kind || '').toUpperCase()) {
    case 'IMAGE': return 'Фото';
    case 'PHOTO': return 'Фото';
    case 'VIDEO': return 'Видео';
    case 'VOICE': return 'Голосовое';
    case 'AUDIO': return 'Аудио';
    case 'VIDEO_MESSAGE': return 'Видеосообщение';
    case 'DOCUMENT': return 'Файл';
    default: break;
  }
  if ((contentType || '').startsWith('image/')) return 'Фото';
  return 'Вложение';
}

/** #538: превью сообщения (MessageResponse или ReplyPreview) одной строкой для цитат и закреплённой полосы. */
function messagePreviewText(message) {
  if (!message) return '';
  if (message.deleted) return 'Сообщение удалено';
  if (message.nonce) return 'Секретное сообщение';
  if (message.body) {
    const t = stripTextStyles(message.body).replace(/\s+/g, ' ').trim();
    return t.length > 90 ? `${t.slice(0, 90)}…` : t;
  }
  if (hasSticker(message)) return 'Стикер';
  if (message.attachments?.length) {
    return attachmentsPreviewText(message.attachments, (a) => attachmentKindLabel(a.kind || message.kind, a.contentType));
  }
  if (message.kind) return attachmentKindLabel(message.kind);
  return '';
}

/** #538: «Переслано от …» — снапшот @nickname автора оригинала (forwardedFrom*), как на Android. */
function forwardedLabel(message, usersById) {
  if (message.forwardedFromNickname) return `Переслано от @${message.forwardedFromNickname}`;
  if (message.forwardedFromUserId) {
    const u = usersById[message.forwardedFromUserId];
    const name = u?.username || userLabel(u, message.forwardedFromUserId);
    return u?.username ? `Переслано от @${name}` : `Переслано от ${name}`;
  }
  return null;
}

function mergeMessages(prev, incoming) {
  const byId = new Map(prev.map((m) => [m.id, m]));
  for (const m of incoming) byId.set(m.id, m);
  return [...byId.values()].sort((a, b) =>
    a.createdAt === b.createdAt ? String(a.id).localeCompare(String(b.id)) : a.createdAt.localeCompare(b.createdAt),
  );
}

// #544: картинка обоев с размытием/затемнением. CSS filter на контейнере размыл бы
// и сообщения, поэтому blur/dim запечены в canvas: рисуем уменьшенную копию (до 1600px
// по большой стороне) с filter blur + кромочным запасом (blur не оставляет прозрачных
// краёв), сверху — тёмный оверлей dim. Возвращает objectURL (вызывающий освобождает).
async function prepareBackgroundBlob(blob, blur, dim) {
  const blurPxAmount = Math.round(Math.min(1, Math.max(0, blur || 0)) * MAX_BLUR_PX);
  const dimAmount = Math.min(1, Math.max(0, dim || 0));
  if (!blurPxAmount && !dimAmount) return URL.createObjectURL(blob);
  let bmp = null;
  try {
    bmp = await createImageBitmap(blob);
  } catch {
    return URL.createObjectURL(blob); // формат не для canvas — показываем как есть
  }
  const scale = Math.min(1, 1600 / Math.max(bmp.width, bmp.height));
  const w = Math.max(1, Math.round(bmp.width * scale));
  const h = Math.max(1, Math.round(bmp.height * scale));
  const canvas = document.createElement('canvas');
  canvas.width = w;
  canvas.height = h;
  const ctx = canvas.getContext('2d');
  if (blurPxAmount && 'filter' in ctx) {
    const pad = blurPxAmount * 2;
    ctx.filter = `blur(${blurPxAmount}px)`;
    ctx.drawImage(bmp, -pad, -pad, w + pad * 2, h + pad * 2);
    ctx.filter = 'none';
  } else {
    ctx.drawImage(bmp, 0, 0, w, h);
  }
  bmp.close?.();
  if (dimAmount > 0) {
    ctx.fillStyle = `rgba(0, 0, 0, ${dimAmount})`;
    ctx.fillRect(0, 0, w, h);
  }
  const out = await new Promise((resolve) => canvas.toBlob(resolve, 'image/jpeg', 0.9));
  return URL.createObjectURL(out || blob);
}

// ---------------- Вложения ----------------

function AttachmentChip({ attachment, onError, compact = false, onOpenImage }) {
  const [thumbUrl, setThumbUrl] = useState(null);
  const [busy, setBusy] = useState(false);
  // #167: отправлено «как файл» (kind DOCUMENT) — чип файла, без миниатюры.
  const isImage = attachment.kind !== 'DOCUMENT' && (attachment.contentType || '').startsWith('image/');
  const isVoice = attachment.kind === 'VOICE' || attachment.kind === 'AUDIO';
  // #543: видеосообщение-«кружок» — круглый плеер (паритет с MediaViews.kt)
  const isVideoMessage = attachment.kind === 'VIDEO_MESSAGE';

  useEffect(() => {
    if (!isImage || isVoice) return undefined;
    let cancelled = false;
    let createdUrl = null;
    api
      .downloadAttachmentBlob(attachment.id)
      .then((blob) => {
        if (cancelled) return;
        createdUrl = URL.createObjectURL(blob);
        setThumbUrl(createdUrl);
      })
      .catch(() => {});
    return () => {
      cancelled = true;
      if (createdUrl) URL.revokeObjectURL(createdUrl);
    };
  }, [attachment.id, isImage, isVoice]);

  const download = async () => {
    setBusy(true);
    try {
      const blob = await api.downloadAttachmentBlob(attachment.id);
      const url = URL.createObjectURL(blob);
      const a = document.createElement('a');
      a.href = url;
      a.download = attachment.fileName || 'file';
      document.body.appendChild(a);
      a.click();
      a.remove();
      setTimeout(() => URL.revokeObjectURL(url), 1000);
    } catch (err) {
      onError?.(errorText(err));
    } finally {
      setBusy(false);
    }
  };

  // #631: стикер — «голый» стикер, никогда не файловый чип.
  if (isStickerAttachment(attachment)) {
    return <StickerImage message={attachment} attachment={attachment} />;
  }

  // #542: голосовое сообщение — отдельный компонент с плеером (#545: onError — для расшифровки)
  if (isVoice) {
    return <VoiceMessage attachment={attachment} compact={compact} onError={onError} />;
  }

  // #543: видеосообщение-«кружок» — круглый плеер
  if (isVideoMessage) {
    return <VideoMessage attachment={attachment} compact={compact} />;
  }

  // #631: клик по картинке/миниатюре открывает лайтбокс; скачивание — отдельная кнопка.
  const openImage = () => onOpenImage?.({
    id: attachment.id,
    fileName: attachment.fileName,
  });

  if (isImage && onOpenImage) {
    if (compact) {
      return (
        <button type="button" className="attachment-chip compact" onClick={openImage} title="Открыть изображение">
          {thumbUrl
            ? <img className="attachment-thumb" src={thumbUrl} alt={attachment.fileName || 'Изображение'} />
            : <span className="attachment-badge">IMG</span>}
        </button>
      );
    }
    return (
      <span className={`attachment-chip image-chip ${thumbUrl ? '' : 'loading'}`}>
        {thumbUrl ? (
          <button type="button" className="attachment-thumb-button" onClick={openImage} title="Открыть изображение">
            <img className="attachment-thumb" src={thumbUrl} alt={attachment.fileName || 'Изображение'} />
          </button>
        ) : (
          <span className="attachment-badge">IMG</span>
        )}
        <span className="attachment-meta">
          <span className="attachment-name">{attachment.fileName}</span>
        </span>
        <button type="button" className="attachment-download" onClick={download} disabled={busy} title="Скачать файл">
          {busy ? '…' : 'Скачать'}
        </button>
      </span>
    );
  }

  return (
    <button type="button" className={`attachment-chip ${compact && thumbUrl ? 'compact' : ''}`} onClick={download} disabled={busy} title="Скачать файл">
      {isImage && thumbUrl ? (
        <img className="attachment-thumb" src={thumbUrl} alt={attachment.fileName} />
      ) : (
        <span className="attachment-badge">{isImage ? 'IMG' : 'FILE'}</span>
      )}
      <span className="attachment-meta">
        <span className="attachment-name">{attachment.fileName}</span>
        {busy && <span className="attachment-size"> · загрузка…</span>}
      </span>
    </button>
  );
}

// ---------------- Авторизация ----------------

function AuthScreen({ onAuthed, joinHint }) {
  const [mode, setMode] = useState('login');
  const [username, setUsername] = useState('');
  const [displayName, setDisplayName] = useState('');
  const [password, setPassword] = useState('');
  const [error, setError] = useState(null);
  const [busy, setBusy] = useState(false);

  const submit = async (e) => {
    e.preventDefault();
    setError(null);
    if (mode === 'register' && password.length < 8) {
      setError('Пароль должен быть не короче 8 символов');
      return;
    }
    setBusy(true);
    try {
      const auth =
        mode === 'register'
          ? await api.register({ username: username.trim(), displayName: displayName.trim(), password })
          : await api.login({ username: username.trim(), password });
      onAuthed(auth);
    } catch (err) {
      setError(errorText(err));
    } finally {
      setBusy(false);
    }
  };

  return (
    <div className="auth-layout">
      <aside className="auth-brand">
        <div className="brand-mark">S</div>
        <h1>Spiritus</h1>
        <p>Мессенджер: личные чаты 1-на-1 и беседы, вложения до 10 МБ и живые уведомления через SSE.</p>
        <ul>
          <li>DIRECT и GROUP-чаты с ролями OWNER / MEMBER</li>
          <li>Поиск людей по @nickname, аватарки и статусы профиля</li>
          <li>Онлайн и «был(а)…» по presence во время SSE-подписки</li>
          <li>Редактирование и мягкое удаление своих сообщений</li>
          <li>Прочитанность по чату и счётчик непрочитанных</li>
        </ul>
      </aside>

      <main className="auth-main">
        <form className="auth-card" onSubmit={submit}>
          <div className="auth-tabs">
            <button type="button" className={mode === 'login' ? 'active' : ''} onClick={() => { setMode('login'); setError(null); }}>
              Вход
            </button>
            <button type="button" className={mode === 'register' ? 'active' : ''} onClick={() => { setMode('register'); setError(null); }}>
              Регистрация
            </button>
          </div>

          <label>
            Username
            <input
              value={username}
              onChange={(e) => setUsername(e.target.value)}
              maxLength={64}
              autoComplete="username"
              required
              placeholder="например, alice"
            />
          </label>

          {mode === 'register' && (
            <label>
              Отображаемое имя
              <input
                value={displayName}
                onChange={(e) => setDisplayName(e.target.value)}
                maxLength={128}
                autoComplete="name"
                required
                placeholder="Как вас будут видеть в чатах"
              />
            </label>
          )}

          <label>
            Пароль
            <input
              type="password"
              value={password}
              onChange={(e) => setPassword(e.target.value)}
              autoComplete={mode === 'register' ? 'new-password' : 'current-password'}
              required
              placeholder={mode === 'register' ? 'Минимум 8 символов' : 'Пароль'}
            />
          </label>

          {joinHint && <p className="auth-hint">Войдите или зарегистрируйтесь — и вы сразу вступите по ссылке-приглашению.</p>}
          {error && <div className="alert alert-error">{error}</div>}

          <button type="submit" className="primary-button" disabled={busy}>
            {busy ? '…' : mode === 'register' ? 'Создать аккаунт' : 'Войти'}
          </button>
          <p className="auth-hint">
            После входа access-токен живёт 15 минут, дальше клиент сам обновляет его по refresh-cookie.
          </p>
        </form>
      </main>
    </div>
  );
}

// ---------------- Создание чата ----------------

function NewChatModal({ meId, onClose, onCreated, onError, onProfiles }) {
  const [mode, setMode] = useState('DIRECT');
  const [directQuery, setDirectQuery] = useState('');
  const [directResults, setDirectResults] = useState([]);
  const [directSearching, setDirectSearching] = useState(false);
  const [directSearchError, setDirectSearchError] = useState(null);
  const [directUser, setDirectUser] = useState(null);
  const [title, setTitle] = useState('');
  const [groupQuery, setGroupQuery] = useState('');
  const [groupResults, setGroupResults] = useState([]);
  const [groupSearching, setGroupSearching] = useState(false);
  const [groupSearchError, setGroupSearchError] = useState(null);
  const [selectedGroupUsers, setSelectedGroupUsers] = useState([]);
  const [error, setError] = useState(null);
  const [busy, setBusy] = useState(false);
  const directSearchSeqRef = useRef(0);
  const groupSearchSeqRef = useRef(0);

  // Поиск по префиксу @username (GET /api/users/search): дебаунс 300 мс,
  // пустой запрос на бэк не отправляем (там это 400), ведущий '@' срезает сервер.
  useEffect(() => {
    if (mode !== 'DIRECT') return undefined;
    const q = directQuery.trim();
    if (q.replace(/^@/, '').trim().length < 1) {
      setDirectResults([]);
      setDirectSearching(false);
      setDirectSearchError(null);
      return undefined;
    }
    setDirectSearching(true);
    const seq = ++directSearchSeqRef.current;
    const timer = setTimeout(async () => {
      try {
        const results = await api.searchUsers(q);
        if (seq !== directSearchSeqRef.current) return;
        setDirectResults(results);
        setDirectSearchError(null);
        onProfiles?.(results);
      } catch (err) {
        if (seq !== directSearchSeqRef.current) return;
        setDirectResults([]);
        setDirectSearchError(errorText(err));
      } finally {
        if (seq === directSearchSeqRef.current) setDirectSearching(false);
      }
    }, 300);
    return () => clearTimeout(timer);
  }, [directQuery, mode, onProfiles]);

  useEffect(() => {
    if (mode !== 'GROUP') return undefined;
    const q = groupQuery.trim();
    if (q.replace(/^@/, '').trim().length < 1) {
      setGroupResults([]);
      setGroupSearching(false);
      setGroupSearchError(null);
      return undefined;
    }
    setGroupSearching(true);
    const seq = ++groupSearchSeqRef.current;
    const timer = setTimeout(async () => {
      try {
        const results = await api.searchUsers(q);
        if (seq !== groupSearchSeqRef.current) return;
        setGroupResults(results);
        setGroupSearchError(null);
        onProfiles?.(results);
      } catch (err) {
        if (seq !== groupSearchSeqRef.current) return;
        setGroupResults([]);
        setGroupSearchError(errorText(err));
      } finally {
        if (seq === groupSearchSeqRef.current) setGroupSearching(false);
      }
    }, 300);
    return () => clearTimeout(timer);
  }, [groupQuery, mode, onProfiles]);

  const pickDirect = (user) => {
    setDirectUser(user);
    setDirectQuery('');
    setDirectResults([]);
    setDirectSearchError(null);
    onProfiles?.([user]);
  };

  const addGroupUser = (user) => {
    setError(null);
    if (user.id === meId) {
      setError('Себя в участники добавлять не нужно — создатель попадает в беседу автоматически');
      return;
    }
    setSelectedGroupUsers((prev) => (prev.some((u) => u.id === user.id) ? prev : [...prev, user]));
    onProfiles?.([user]);
  };

  const create = async (e) => {
    e.preventDefault();
    setError(null);
    setBusy(true);
    try {
      let chat;
      if (mode === 'DIRECT') {
        const id = directUser?.id;
        if (!id) throw new Error('Выберите собеседника поиском по @nickname выше');
        if (id === meId) throw new Error('Нельзя создать DIRECT-чат с самим собой');
        chat = await api.post('/api/chats', { type: 'DIRECT', participantIds: [id] });
      } else {
        if (!title.trim()) throw new Error('Для беседы нужно название');
        const ids = selectedGroupUsers.map((u) => u.id).filter((id) => id !== meId);
        if (!ids.length) throw new Error('Добавьте хотя бы одного участника поиском по @nickname');
        chat = await api.post('/api/chats', {
          type: 'GROUP',
          title: title.trim(),
          participantIds: ids,
        });
      }
      onCreated(chat);
    } catch (err) {
      setError(errorText(err));
      onError?.(errorText(err));
    } finally {
      setBusy(false);
    }
  };

  return (
    <div className="modal-backdrop" onClick={onClose}>
      <div className="modal" onClick={(e) => e.stopPropagation()}>
        <div className="modal-header">
          <h2>Новый чат</h2>
          <button type="button" className="icon-button" onClick={onClose} aria-label="Закрыть"><Icon name="close" /></button>
        </div>

        <div className="auth-tabs">
          <button type="button" className={mode === 'DIRECT' ? 'active' : ''} onClick={() => setMode('DIRECT')}>Личный (DIRECT)</button>
          <button type="button" className={mode === 'GROUP' ? 'active' : ''} onClick={() => setMode('GROUP')}>Беседа (GROUP)</button>
        </div>

        <p className="modal-note">
          Собеседника можно найти по префиксу @username (без учёта регистра)
          и выбрать из результатов поиска.
        </p>

        <form onSubmit={create}>
          {mode === 'DIRECT' ? (
            <>
              <div className="field">
                <span className="field-caption">Поиск по @nickname</span>
                <input
                  aria-label="Поиск по @nickname"
                  value={directQuery}
                  onChange={(e) => setDirectQuery(e.target.value)}
                  placeholder="@alice…"
                  autoComplete="off"
                />
                {directSearching && <p className="muted small-text">Ищем…</p>}
                {directSearchError && <div className="alert alert-error">{directSearchError}</div>}
                {!directSearching && !directResults.length && directQuery.trim().replace(/^@/, '').trim().length >= 1 && (
                  <p className="muted small-text">Никого не найдено. Поиск — по префиксу username, регистр не важен.</p>
                )}
                <UserSearchList users={directResults} onPick={pickDirect} />
              </div>

              {directUser && (
                <div className="found-user">
                  <Avatar profile={directUser} showPresence />
                  <span>
                    <strong>{userLabel(directUser, directUser.id)}</strong>
                    <small>@{directUser.username}{presenceText(directUser) ? ` · ${presenceText(directUser)}` : ''}</small>
                    {directUser.statusText && <small className="status-line">«{directUser.statusText}»</small>}
                  </span>
                </div>
              )}
            </>
          ) : (
            <>
              <label>
                Название беседы
                <input value={title} onChange={(e) => setTitle(e.target.value)} maxLength={255} placeholder="Например, Команда" />
              </label>
              <div className="field">
                <span className="field-caption">Добавить участника — поиск по @nickname</span>
                <input
                  aria-label="Поиск участника по @nickname"
                  value={groupQuery}
                  onChange={(e) => setGroupQuery(e.target.value)}
                  placeholder="@bob…"
                  autoComplete="off"
                />
                {groupSearching && <p className="muted small-text">Ищем…</p>}
                {groupSearchError && <div className="alert alert-error">{groupSearchError}</div>}
                {!groupSearching && !groupResults.length && groupQuery.trim().replace(/^@/, '').trim().length >= 1 && (
                  <p className="muted small-text">Никого не найдено. Поиск — по префиксу username.</p>
                )}
                <UserSearchList
                  users={groupResults}
                  onPick={(u) => { addGroupUser(u); setGroupQuery(''); setGroupResults([]); }}
                  disabledIds={new Set(selectedGroupUsers.map((u) => u.id))}
                />
              </div>

              {!!selectedGroupUsers.length && (
                <div className="field">
                  <span className="field-caption">Участники ({selectedGroupUsers.length})</span>
                  <div className="selected-users">
                    {selectedGroupUsers.map((u) => (
                      <span className="selected-user" key={u.id}>
                        <Avatar profile={u} sizeClass="small-avatar" showPresence />
                        <span title={`@${u.username}`}>
                          {userLabel(u, u.id)}
                          <small>@{u.username}</small>
                        </span>
                        <button
                          type="button"
                          className="icon-button"
                          onClick={() => setSelectedGroupUsers((prev) => prev.filter((x) => x.id !== u.id))}
                          aria-label={`Убрать ${userLabel(u, u.id)}`}
                        >
                          <Icon name="close" />
                        </button>
                      </span>
                    ))}
                  </div>
                </div>
              )}
            </>
          )}

          {error && <div className="alert alert-error">{error}</div>}
          <button type="submit" className="primary-button" disabled={busy}>
            {busy ? 'Создаём…' : mode === 'DIRECT' ? 'Открыть личный чат' : 'Создать беседу'}
          </button>
        </form>
      </div>
    </div>
  );
}

// ---------------- Пересылка (#538) ----------------

/** Модалка выбора чатов для пересылки: список чатов с поиском по названию/превью. */
function ForwardModal({ chats, meId, usersById, message, onClose, onForward, busy, title = 'Переслать сообщение' }) {
  const [query, setQuery] = useState('');
  const q = query.trim().toLowerCase();
  const filtered = chats.filter((chat) => {
    if (!q) return true;
    const haystack = [chatTitle(chat, meId, usersById), lastMessagePreview(chat)]
      .join(' ')
      .toLowerCase();
    return haystack.includes(q);
  });
  const preview = message ? messagePreviewText(message) : '';
  return (
    <div className="modal-backdrop" onClick={onClose}>
      <div className="modal" onClick={(e) => e.stopPropagation()}>
        <div className="modal-header">
          <h2>{title}</h2>
          <button type="button" className="icon-button" onClick={onClose} aria-label="Закрыть"><Icon name="close" /></button>
        </div>
        {preview && (
          <div className="forward-source">
            <span className="muted small-text">Оригинал</span>
            <small>{preview}</small>
          </div>
        )}
        <input
          aria-label="Поиск чата для пересылки"
          value={query}
          onChange={(e) => setQuery(e.target.value)}
          placeholder="Поиск чата…"
          autoComplete="off"
          autoFocus
        />
        <div className="forward-chat-list">
          {!filtered.length && <p className="muted small-text pad">Чатов не найдено</p>}
          {filtered.map((chat) => (
            <button
              type="button"
              key={chat.id}
              className="chat-item forward-chat-item"
              onClick={() => onForward(chat.id)}
              disabled={busy}
            >
              <Avatar
                profile={chatAvatarProfile(chat, meId, usersById)}
                name={chatTitle(chat, meId, usersById)}
                icon={isSavedChat(chat) ? 'bookmark' : null}
              />
              <span className="chat-item-text">
                <strong>{chatTitle(chat, meId, usersById)}</strong>
                <small className="muted">{lastMessagePreview(chat)}</small>
              </span>
            </button>
          ))}
        </div>
      </div>
    </div>
  );
}

// ---------------- Приложение ----------------

/** #540: выбор папки для чата — «Без папки» + папки пользователя (текущая с галочкой). */
function FolderPickerModal({ folders, currentFolderId, busy, onClose, onPick }) {
  return (
    <div className="modal-backdrop" onClick={onClose}>
      <div className="modal" onClick={(e) => e.stopPropagation()}>
        <div className="modal-header">
          <h2>Перенести в папку</h2>
          <button type="button" className="icon-button" onClick={onClose} aria-label="Закрыть"><Icon name="close" /></button>
        </div>
        <div className="folder-picker-list">
          <button type="button" className="folder-pick" disabled={busy} onClick={() => onPick(null)}>
            <span>Без папки</span>
            {!currentFolderId && <span className="folder-pick-check">✓</span>}
          </button>
          {folders.map((folder) => (
            <button type="button" key={folder.id} className="folder-pick" disabled={busy} onClick={() => onPick(folder.id)}>
              <span>{folder.title}</span>
              {currentFolderId === folder.id && <span className="folder-pick-check">✓</span>}
            </button>
          ))}
        </div>
        <p className="modal-note">Чат увидят только вы; у собеседников список чатов не меняется.</p>
      </div>
    </div>
  );
}

/** #540: управление папками — создание, переименование, удаление (чаты остаются в «Все»). */
function FolderManageModal({ folders, busy, onClose, onCreate, onRename, onDelete }) {
  const [newTitle, setNewTitle] = useState('');
  const [editingId, setEditingId] = useState(null);
  const [editTitle, setEditTitle] = useState('');
  const canCreate = folders.length < FOLDER_LIMIT;

  const submitCreate = async (e) => {
    e.preventDefault();
    const ok = await onCreate(newTitle);
    if (ok) setNewTitle('');
  };

  const startRename = (folder) => {
    setEditingId(folder.id);
    setEditTitle(folder.title);
  };

  const submitRename = async (e) => {
    e.preventDefault();
    const ok = await onRename(editingId, editTitle);
    if (ok) {
      setEditingId(null);
      setEditTitle('');
    }
  };

  return (
    <div className="modal-backdrop" onClick={onClose}>
      <div className="modal" onClick={(e) => e.stopPropagation()}>
        <div className="modal-header">
          <h2>Папки чатов</h2>
          <button type="button" className="icon-button" onClick={onClose} aria-label="Закрыть"><Icon name="close" /></button>
        </div>
        <form className="folder-create-row" onSubmit={submitCreate}>
          <input
            aria-label="Название новой папки"
            value={newTitle}
            onChange={(e) => setNewTitle(e.target.value)}
            placeholder={`Новая папка (до ${FOLDER_TITLE_MAX} символов)`}
            maxLength={FOLDER_TITLE_MAX}
            autoComplete="off"
          />
          <button type="submit" className="primary-button compact" disabled={busy || !canCreate || !newTitle.trim()}>
            Создать
          </button>
        </form>
        {!canCreate && <p className="modal-note">Достигнут лимит — максимум {FOLDER_LIMIT} папок.</p>}
        <div className="folder-manage-list">
          {!folders.length && <p className="muted small-text pad">Папок пока нет. Создайте первую выше.</p>}
          {folders.map((folder) => (
            <div key={folder.id} className="folder-manage-row">
              {editingId === folder.id ? (
                <form className="folder-create-row" onSubmit={submitRename}>
                  <input
                    aria-label="Новое название папки"
                    value={editTitle}
                    onChange={(e) => setEditTitle(e.target.value)}
                    maxLength={FOLDER_TITLE_MAX}
                    autoFocus
                    autoComplete="off"
                  />
                  <button type="submit" className="primary-button compact" disabled={busy || !editTitle.trim()}>Сохранить</button>
                  <button type="button" className="secondary-button compact" disabled={busy} onClick={() => setEditingId(null)}>Отмена</button>
                </form>
              ) : (
                <>
                  <span className="folder-manage-title" title={folder.title}>
                    {folder.title}
                    {folder.chatCount > 0 ? <small className="muted"> · чатов: {folder.chatCount}</small> : null}
                  </span>
                  <span className="folder-manage-actions">
                    <button type="button" className="link-button" disabled={busy} onClick={() => startRename(folder)}>
                      Переименовать
                    </button>
                    <button type="button" className="link-button danger" disabled={busy} onClick={() => onDelete(folder)}>
                      Удалить
                    </button>
                  </span>
                </>
              )}
            </div>
          ))}
        </div>
        <p className="modal-note">Удаление папки не удаляет чаты — они остаются в списке «Все».</p>
      </div>
    </div>
  );
}

/**
 * #544: оформление чата — обои (цвет/градиент/картинка) с областью применения
 * («этот чат» — личный фон по chatId; «все чаты» — общий, chatId=null).
 * Для OWNER/ADMIN беседы/канала — дополнительно админский фон «для всех участников»
 * (PUT /api/chats/{chatId}/wallpaper, #405) и «скрыть у себя» (wallpaper/hidden).
 * Личный фон видит только владелец; собеседник его не видит.
 */
function ChatBackgroundModal({
  chatTitle,
  initialSpec,
  canManageWallpaper,
  wallpaperHidden,
  busy,
  onClose,
  onSave,
  onReset,
  onSetWallpaper,
  onResetWallpaper,
  onToggleWallpaperHidden,
}) {
  const initialGradient =
    initialSpec?.type === 'gradient'
      ? PRESET_GRADIENTS.findIndex(([a, b]) => a === initialSpec.color && b === (initialSpec.color2 || initialSpec.color))
      : -1;
  const [scope, setScope] = useState('chat'); // 'chat' | 'default'
  const [tab, setTab] = useState(
    initialSpec?.type === 'gradient' ? 'gradient' : initialSpec?.type === 'image' ? 'image' : 'color',
  );
  const [colorIdx, setColorIdx] = useState(0);
  const [gradIdx, setGradIdx] = useState(initialGradient >= 0 ? initialGradient : 0);
  const [imageId, setImageId] = useState(initialSpec?.type === 'image' ? initialSpec.attachmentId : null);
  const [imageName, setImageName] = useState(null);
  const [uploading, setUploading] = useState(false);
  const [uploadError, setUploadError] = useState(null);
  const [blur, setBlur] = useState(initialSpec?.blur || 0);
  const [dim, setDim] = useState(initialSpec?.dim || 0);
  const bgFileRef = useRef(null);

  const buildSpec = () => ({
    type: tab,
    color: tab === 'gradient' ? PRESET_GRADIENTS[gradIdx][0] : PRESET_COLORS[colorIdx],
    color2: tab === 'gradient' ? PRESET_GRADIENTS[gradIdx][1] : null,
    angle: DEFAULT_ANGLE,
    attachmentId: tab === 'image' ? imageId : null,
    blur: tab === 'image' ? blur : 0,
    dim,
    fixed: false, // #544: fixed (фон по размеру экрана) — опция Android, веб игнорирует
  });

  const pickImage = async (e) => {
    const file = e.target.files?.[0];
    e.target.value = '';
    if (!file) return;
    if (!(file.type || '').startsWith('image/')) {
      setUploadError('Нужен файл картинки');
      return;
    }
    if (file.size > MAX_ATTACHMENT_BYTES) {
      setUploadError(`Файл больше ${MAX_ATTACHMENT_BYTES / (1024 * 1024)} МБ`);
      return;
    }
    setUploading(true);
    setUploadError(null);
    try {
      const att = await api.uploadAttachment(file); // тот же загрузчик, что и вложения (#544)
      setImageId(att.id);
      setImageName(file.name);
    } catch (err) {
      setUploadError(errorText(err));
    } finally {
      setUploading(false);
    }
  };

  const submit = async () => {
    const ok = await onSave(scope, buildSpec());
    if (ok !== false) onClose();
  };

  const submitReset = async () => {
    const ok = await onReset(scope);
    if (ok !== false) onClose();
  };

  return (
    <div className="modal-backdrop" onClick={onClose}>
      <div className="modal" onClick={(e) => e.stopPropagation()}>
        <div className="modal-header">
          <h2>Оформление чата{chatTitle ? ` · ${chatTitle}` : ''}</h2>
          <button type="button" className="icon-button" onClick={onClose} aria-label="Закрыть"><Icon name="close" /></button>
        </div>

        <div className="bg-scope-row" role="group" aria-label="Куда применить фон">
          <button type="button" aria-pressed={scope === 'chat'} disabled={busy} onClick={() => setScope('chat')}>
            Этот чат
          </button>
          <button type="button" aria-pressed={scope === 'default'} disabled={busy} onClick={() => setScope('default')}>
            Все чаты
          </button>
        </div>

        <div className="bg-tabs" role="group" aria-label="Тип фона">
          <button type="button" aria-pressed={tab === 'color'} disabled={busy} onClick={() => setTab('color')}>Цвет</button>
          <button type="button" aria-pressed={tab === 'gradient'} disabled={busy} onClick={() => setTab('gradient')}>Градиент</button>
          <button type="button" aria-pressed={tab === 'image'} disabled={busy} onClick={() => setTab('image')}>Картинка</button>
        </div>

        {tab === 'color' && (
          <div className="bg-swatches">
            {PRESET_COLORS.map((c, i) => (
              <button
                key={c}
                type="button"
                className={`bg-swatch ${colorIdx === i ? 'selected' : ''}`}
                style={{ background: hexToCss(c) }}
                aria-label={`Цвет ${c}`}
                disabled={busy}
                onClick={() => setColorIdx(i)}
              />
            ))}
          </div>
        )}

        {tab === 'gradient' && (
          <div className="bg-swatches">
            {PRESET_GRADIENTS.map(([a, b], i) => (
              <button
                key={`${a}-${b}`}
                type="button"
                className={`bg-swatch ${gradIdx === i ? 'selected' : ''}`}
                style={{ background: `linear-gradient(90deg, ${hexToCss(a)}, ${hexToCss(b)})` }}
                aria-label={`Градиент ${a} → ${b}`}
                disabled={busy}
                onClick={() => setGradIdx(i)}
              />
            ))}
          </div>
        )}

        {tab === 'image' && (
          <div className="bg-image-row">
            <input ref={bgFileRef} type="file" accept="image/*" hidden onChange={pickImage} />
            <button type="button" className="secondary-button" disabled={busy || uploading} onClick={() => bgFileRef.current?.click()}>
              {uploading ? 'Загружаем…' : imageId ? 'Другая картинка' : 'Выбрать картинку'}
            </button>
            {imageId && <span className="muted small-text bg-image-name" title={imageName || ''}>{imageName || 'Картинка выбрана'}</span>}
            {uploadError && <div className="alert alert-error">{uploadError}</div>}
          </div>
        )}

        {tab === 'image' && (
          <label className="bg-slider">
            Размытие
            <input type="range" min="0" max="1" step="0.05" value={blur} disabled={busy} onChange={(e) => setBlur(Number(e.target.value))} />
            <span>{Math.round(blur * MAX_BLUR_PX)}px</span>
          </label>
        )}
        <label className="bg-slider">
          Затемнение
          <input type="range" min="0" max="1" step="0.05" value={dim} disabled={busy} onChange={(e) => setDim(Number(e.target.value))} />
          <span>{Math.round(dim * 100)}%</span>
        </label>

        <div className="bg-actions">
          <button type="button" className="primary-button" disabled={busy || (tab === 'image' && !imageId)} onClick={submit}>
            Применить
          </button>
          <button type="button" className="secondary-button" disabled={busy} onClick={submitReset}>
            Сбросить
          </button>
        </div>

        {canManageWallpaper && (
          <div className="bg-admin">
            <div className="field-caption">Фон для всех участников (OWNER/ADMIN)</div>
            <div className="bg-actions">
              <button type="button" className="secondary-button" disabled={busy} onClick={() => onSetWallpaper(buildSpec())}>
                Задать для всех
              </button>
              <button type="button" className="link-button danger" disabled={busy} onClick={onResetWallpaper}>
                Убрать фон чата
              </button>
            </div>
            <label className="bg-slider bg-check">
              <input
                type="checkbox"
                checked={Boolean(wallpaperHidden)}
                disabled={busy}
                onChange={(e) => onToggleWallpaperHidden(e.target.checked)}
              />
              Скрыть фон этого чата у себя
            </label>
          </div>
        )}

        <p className="modal-note">Личный фон видите только вы — у собеседников оформление не меняется.</p>
      </div>
    </div>
  );
}

export default function App() {
  const [bootLoading, setBootLoading] = useState(true);
  const [user, setUser] = useState(() => api.storedUser());
  const [accessToken, setAccessToken] = useState(() => api.accessToken);
  // #549: /join/<токен> — токен переживает форму входа; autoJoin, если пришли без сессии.
  const [joinToken, setJoinToken] = useState(() => {
    const t = parseJoinToken(window.location.pathname);
    if (t) rememberPendingJoin(t);
    return t || readPendingJoin();
  });
  // авто-вступление — если вход произошёл на экране AuthScreen (см. handleAuthed), а не по живой сессии
  const [joinAuto, setJoinAuto] = useState(false);
  const finishJoin = () => {
    clearPendingJoin();
    setJoinToken(null);
    if (window.location.pathname.startsWith('/join/')) window.history.replaceState(null, '', '/');
  };

  const [rawChats, setChats] = useState([]);
  // #548: свои имя/фото контактов (видны только мне), накладываются поверх ответов сервера.
  const [contactOv, setContactOv] = useState({});
  const [ovBusy, setOvBusy] = useState(false);
  const [ovError, setOvError] = useState(null);
  const ovAvatarInputRef = useRef(null);
  const chats = useMemo(
    () => rawChats.map((c) => applyOverridesToChat(c, contactOv, user?.id || null)),
    [rawChats, contactOv, user?.id],
  );
  const [nextCursor, setNextCursor] = useState(null);
  const [chatsLoading, setChatsLoading] = useState(false);
  const [chatsLoadingMore, setChatsLoadingMore] = useState(false);
  const [chatsError, setChatsError] = useState(null);
  const [chatQuery, setChatQuery] = useState('');
  // #540: папки чатов — вкладки над списком, выбранная папка, меню чата, модалки папок.
  // selectedFolder: null — «Все», NO_FOLDER — «Без папки», иначе id папки (как ChatListState на Android).
  const [folders, setFolders] = useState([]);
  const [selectedFolder, setSelectedFolder] = useState(null);
  const [folderManageOpen, setFolderManageOpen] = useState(false);
  const [folderPickerChatId, setFolderPickerChatId] = useState(null);
  const [chatMenu, setChatMenu] = useState(null); // { chatId, x, y } — контекстное меню чата
  const [folderBusy, setFolderBusy] = useState(false);
  // #544: обои чатов — личные фоны пользователя (общий + по чатам), модалка
  // «Оформление чата» и objectURL картинки фона открытого чата.
  const [chatBackgrounds, setChatBackgrounds] = useState([]);
  const [bgEditor, setBgEditor] = useState(null); // { chatId }
  const [bgBusy, setBgBusy] = useState(false);
  const [bgImageUrl, setBgImageUrl] = useState(null);

  const [selectedChatId, setSelectedChatId] = useState(null);
  const [chatDetail, setChatDetail] = useState(null);
  const [messages, setMessages] = useState([]);
  // #157: фильтр ленты по хэштегу (тап по #тегу) — по уже загруженным сообщениям чата.
  const [hashtagFilter, setHashtagFilter] = useState(null);
  const [messagesLoading, setMessagesLoading] = useState(false);
  const [messagesError, setMessagesError] = useState(null);
  const [hasMoreOlder, setHasMoreOlder] = useState(false);
  const [loadingOlder, setLoadingOlder] = useState(false);
  const [showInfo, setShowInfo] = useState(false);

  const [usersById, setUsersById] = useState({});
  const [draft, setDraft] = useState('');
  // #463: панель эмодзи/стикеров, подсказки и автозамена
  const draftRef = useRef(null);
  const caretToRef = useRef(null);
  const [caret, setCaret] = useState(0);
  const [emojiOpen, setEmojiOpen] = useState(false);
  const [emojiManagerOpen, setEmojiManagerOpen] = useState(false);
  const [stickerRecents, setStickerRecents] = useState(loadStickerRecents);
  const [stickerFavorites] = useState(loadStickerFavorites);
  const [emojiPrefs, setEmojiPrefs] = useState(loadEmojiPrefs);
  const [emojiRecents, setEmojiRecents] = useState(loadRecents);
  const emojiData = useEmojiData(emojiOpen || (!!draft && (emojiPrefs.suggest || emojiPrefs.autoReplace)));
  const [pendingFiles, setPendingFiles] = useState([]);
  const [sending, setSending] = useState(false);
  const [composerError, setComposerError] = useState(null);
  const [editingId, setEditingId] = useState(null);
  // #631: полноэкранный просмотр изображений — { items: [{id, fileName, src}], index }.
  const [lightbox, setLightbox] = useState(null);
  const openLightbox = useCallback((items, index = 0) => setLightbox({ items, index }), []);
  // #538: действия с сообщениями — ответ, контекстное меню, пересылка
  const [replyTo, setReplyTo] = useState(null);
  const [msgMenu, setMsgMenu] = useState(null);
  const [forwardMsg, setForwardMsg] = useState(null);
  const [forwardBusy, setForwardBusy] = useState(false);
  // #539: индикатор «печатает…» — chatId -> { userId: момент, до которого показываем }.
  const [typingMap, setTypingMap] = useState({});
  const typingSentAtRef = useRef({});

  const [profileOpen, setProfileOpen] = useState(false);
  // #633: поп-ап профиля пользователя, открытый по аватару/имени собеседника.
  const [contactProfile, setContactProfile] = useState(null);
  const [settingsOpen, setSettingsOpen] = useState(false);
  const [sessionsOpen, setSessionsOpen] = useState(false); // #550
  const [changePasswordOpen, setChangePasswordOpen] = useState(false); // #704
  const [newChatOpen, setNewChatOpen] = useState(false);
  // #541: тема (system/light/dark; отсутствие ключа = system, старое 'dark' от #602 работает)
  // и размер текста (compact/normal/large → --font-scale). Логика — src/lib/theme.js.
  const [themeMode, setThemeMode] = useState(() => readThemeMode());
  const [fontSize, setFontSize] = useState(() => readFontSize());
  const [systemPrefersDark, setSystemPrefersDark] = useState(() => window.matchMedia?.('(prefers-color-scheme: dark)').matches ?? false);
  const [profileName, setProfileName] = useState('');
  const [profileStatus, setProfileStatus] = useState('');
  const [profileSaving, setProfileSaving] = useState(false);
  const [avatarBusy, setAvatarBusy] = useState(false);
  const [avatarError, setAvatarError] = useState(null);
  const [avatarBump, setAvatarBump] = useState(0);

  const [addParticipantBusy, setAddParticipantBusy] = useState(false);
  const [addParticipantQuery, setAddParticipantQuery] = useState('');
  const [addParticipantResults, setAddParticipantResults] = useState([]);
  const [addParticipantSearching, setAddParticipantSearching] = useState(false);
  const [addParticipantSearchError, setAddParticipantSearchError] = useState(null);

  const [sseConnected, setSseConnected] = useState(false);
  const [toast, setToast] = useState(null);

  // #578: темы форума-группы; activeTopic == null в форуме — показываем список тем.
  const [topics, setTopics] = useState([]);
  const [topicsLoading, setTopicsLoading] = useState(false);
  const [topicsError, setTopicsError] = useState(null);
  const [activeTopic, setActiveTopic] = useState(null);
  const activeTopicRef = useRef(null);
  const topicsRef = useRef([]);
  const forumRef = useRef(false);
  const chatForum = Boolean(chatDetail?.forum);
  useEffect(() => {
    forumRef.current = chatForum;
    if (!chatForum) {
      // Форум выключили (или чат не форум): лента снова общая.
      topicsRef.current = [];
      setTopics([]);
      if (activeTopicRef.current) {
        activeTopicRef.current = null;
        setActiveTopic(null);
      }
    }
  }, [chatForum]);

  const userRef = useRef(null);
  // #635: звуки разрешены только после первого взаимодействия пользователя со страницей.
  useEffect(() => { initSounds(); }, []);
  const selectedChatIdRef = useRef(null);
  // #635: актуальный список чатов для звуковых настроек в SSE-обработчике.
  const chatsRef = useRef([]);
  chatsRef.current = chats;
  const messagesRef = useRef([]);
  const usersRef = useRef({});
  const fetchingUsersRef = useRef(new Set());
  const nextCursorRef = useRef(null);
  const messagesScrollRef = useRef(null);
  const chatSearchRef = useRef(null);
  const fileInputRef = useRef(null);
  const avatarInputRef = useRef(null);
  const addParticipantSearchSeqRef = useRef(0);
  const chatsRefreshTimerRef = useRef(null);
  const toastTimerRef = useRef(null);

  const meId = user?.id || null;

  const showToast = useCallback((text) => {
    setToast(text);
    clearTimeout(toastTimerRef.current);
    toastTimerRef.current = setTimeout(() => setToast(null), 4000);
  }, []);

  const applyMessages = useCallback((updater) => {
    setMessages((prev) => {
      const next = typeof updater === 'function' ? updater(prev) : updater;
      messagesRef.current = next;
      return next;
    });
  }, []);

  // #541: итоговая тема и применение (dataset.theme + meta theme-color + сохранение).
  const isDarkTheme = resolveTheme(themeMode, systemPrefersDark);
  useEffect(() => {
    document.documentElement.dataset.theme = isDarkTheme ? 'dark' : 'light';
    const meta = document.querySelector('meta[name="theme-color"]');
    if (meta) meta.setAttribute('content', themeColorFor(isDarkTheme));
    writeThemeMode(themeMode);
  }, [themeMode, isDarkTheme]);

  // #541: «системная» тема следует за prefers-color-scheme на лету.
  useEffect(() => {
    const mq = window.matchMedia('(prefers-color-scheme: dark)');
    const onChange = (e) => setSystemPrefersDark(e.matches);
    mq.addEventListener('change', onChange);
    return () => mq.removeEventListener('change', onChange);
  }, []);

  // #541: размер текста — CSS-переменная --font-scale (шрифт сообщений и списка чатов).
  useEffect(() => {
    document.documentElement.style.setProperty('--font-scale', String(fontScaleOf(fontSize)));
    writeFontSize(fontSize);
  }, [fontSize]);

  useEffect(() => {
    usersRef.current = usersById;
  }, [usersById]);

  useEffect(() => {
    userRef.current = user;
  }, [user]);

  // Fallback для развёрнутого бэка со сломанным GET /api/chats (500 на старом
  // postgres-запросе, см. JpaChatRepository): запоминаем id чатов, которые
  // клиент уже видел (создание, открытие, SSE-уведомления), и при ошибке
  // списка достраиваем его через GET /api/chats/{id}. После фикса бэка
  // основной путь снова работает и fallback не используется.
  const rememberChatId = useCallback((chatId) => {
    const userId = userRef.current?.id;
    if (!userId || !chatId) return;
    const key = `spiritus.knownChats.${userId}`;
    try {
      const known = JSON.parse(localStorage.getItem(key) || '[]');
      if (!known.includes(chatId)) {
        localStorage.setItem(key, JSON.stringify([chatId, ...known].slice(0, 200)));
      }
    } catch {
      // localStorage недоступен — обойдёмся без fallback.
    }
  }, []);

  const knownChatIds = useCallback(() => {
    const userId = userRef.current?.id;
    if (!userId) return [];
    try {
      const parsed = JSON.parse(localStorage.getItem(`spiritus.knownChats.${userId}`) || '[]');
      return Array.isArray(parsed) ? parsed : [];
    } catch {
      return [];
    }
  }, []);

  // ParticipantResponse уже содержит профиль (аватар/статус/online/lastSeenAt) —
  // сеем кэш из ответов чатов, GET /api/users/{id} остаётся только запасным путём.
  const seedUsers = useCallback((profiles) => {
    const list = (profiles || []).filter((p) => p?.id);
    if (!list.length) return;
    setUsersById((prev) => {
      const next = { ...prev };
      for (const p of list) {
        const old = next[p.id] || {};
        next[p.id] = {
          ...old,
          ...p,
          username: p.username || old.username || null,
          displayName: p.displayName || old.displayName || null,
          avatarUrl: p.avatarUrl !== undefined ? p.avatarUrl : old.avatarUrl || null,
          statusText: p.statusText !== undefined ? p.statusText : old.statusText || null,
          online: p.online !== undefined ? Boolean(p.online) : Boolean(old.online),
          lastSeenAt: p.lastSeenAt !== undefined ? p.lastSeenAt : old.lastSeenAt || null,
          nowPlaying: p.nowPlaying !== undefined ? p.nowPlaying : old.nowPlaying || null,
          updatedAt: p.updatedAt || old.updatedAt || null,
        };
      }
      return next;
    });
  }, []);

  const seedFromParticipants = useCallback(
    (participants) => seedUsers((participants || []).map(participantProfile)),
    [seedUsers],
  );

  const resolveUsers = useCallback(async (ids) => {
    const missing = [...new Set(ids || [])].filter(
      (id) => id && !usersRef.current[id] && !fetchingUsersRef.current.has(id),
    );
    if (!missing.length) return;
    missing.forEach((id) => fetchingUsersRef.current.add(id));
    const results = await Promise.allSettled(missing.map((id) => api.get(`/api/users/${id}`)));
    const found = {};
    results.forEach((result, i) => {
      fetchingUsersRef.current.delete(missing[i]);
      if (result.status === 'fulfilled' && result.value) found[missing[i]] = result.value;
    });
    if (Object.keys(found).length) setUsersById((prev) => ({ ...prev, ...found }));
  }, []);

  const scrollMessagesToBottom = useCallback(() => {
    requestAnimationFrame(() => {
      const el = messagesScrollRef.current;
      if (el) el.scrollTop = el.scrollHeight;
    });
  }, []);

  // #538: прокрутка к сообщению (цитата ответа, закреплённая полоса) с короткой подсветкой.
  const jumpToMessage = useCallback((messageId) => {
    if (!messageId) return;
    const el = messagesScrollRef.current?.querySelector(`[data-message-id="${messageId}"]`);
    if (!el) {
      showToast('Сообщения нет в загруженной истории');
      return;
    }
    el.scrollIntoView({ behavior: 'smooth', block: 'center' });
    el.classList.add('flash-highlight');
    setTimeout(() => el.classList.remove('flash-highlight'), 1600);
  }, [showToast]);

  // #538: перечитать детали чата — закреплённое сообщение и роли (после закрепления/снятия).
  const refreshChatDetail = useCallback(async (chatId) => {
    try {
      const detail = await api.get(`/api/chats/${chatId}`);
      if (selectedChatIdRef.current !== chatId) return detail;
      setChatDetail(detail);
      setChats((prev) => prev.map((c) => (c.id === chatId ? { ...c, pinnedMessage: detail.pinnedMessage } : c)));
      return detail;
    } catch {
      return null;
    }
  }, []);

  // Версия веб-сборки → сервер (#697), после входа: раз за загрузку страницы на пользователя, не чаще раза в сутки.
  const signedInUserId = user?.id;
  useEffect(() => {
    if (!signedInUserId) return;
    reportVersionIfChanged({
      version: currentAppVersion(),
      userId: signedInUserId,
      storage: typeof localStorage !== 'undefined' ? localStorage : null,
      send: (v) => api.reportAppVersion('web', v),
    });
  }, [signedInUserId]);

  // --- Загрузка сессии: токен из localStorage, иначе api сам попробует refresh по cookie ---
  useEffect(() => {
    let cancelled = false;
    api.onTokenChange = (auth) => {
      if (cancelled) return;
      setAccessToken(auth.accessToken);
      // AuthResponse без профильных полей: при refresh сохраняем уже загруженные
      // avatarUrl/statusText/online/lastSeenAt, иначе после обновления токена
      // аватарка и статус в интерфейсе пропадут.
      setUser((prev) =>
        prev && prev.id === auth.id
          ? { ...prev, username: auth.username || prev.username, displayName: auth.displayName || prev.displayName }
          : { id: auth.id, username: auth.username, displayName: auth.displayName },
      );
    };
    api.onAuthExpired = () => {
      if (cancelled) return;
      setUser(null);
      setAccessToken(null);
    };
    (async () => {
      try {
        const me = await api.get('/api/users/me');
        if (!cancelled) {
          api.storeProfile(me);
          setUser(me);
          setUsersById((prev) => ({ ...prev, [me.id]: me }));
          setAccessToken(api.accessToken);
        }
      } catch (err) {
        if (!cancelled && err?.status === 401) {
          setUser(null);
          setAccessToken(null);
        }
      } finally {
        if (!cancelled) setBootLoading(false);
      }
    })();
    return () => {
      cancelled = true;
    };
  }, []);

  const loadChats = useCallback(
    async ({ append = false } = {}) => {
      if (append) setChatsLoadingMore(true);
      else setChatsLoading(true);
      setChatsError(null);
      try {
        const cursor = append ? nextCursorRef.current : null;
        const qs = new URLSearchParams({ limit: String(PAGE_LIMIT) });
        if (cursor) qs.set('cursor', cursor);
        const page = await api.get(`/api/chats?${qs.toString()}`);
        const items = page.items || [];
        setChats((prev) => {
          if (!append) return items;
          const ids = new Set(prev.map((c) => c.id));
          return [...prev, ...items.filter((c) => !ids.has(c.id))];
        });
        setNextCursor(page.nextCursor || null);
        nextCursorRef.current = page.nextCursor || null;
        seedFromParticipants(items.flatMap((c) => c.participants || []));
        if (items.length) {
          resolveUsers(items.map((c) => c.lastMessage?.senderId).filter(Boolean));
        }
      } catch (err) {
        if (!append && knownChatIds().length) {
          console.warn('GET /api/chats недоступен, собираем список из известных чатов', err);
          const results = await Promise.allSettled(knownChatIds().map((id) => api.get(`/api/chats/${id}`)));
          const items = results
            .filter((r) => r.status === 'fulfilled' && r.value)
            .map((r) => r.value)
            .sort((a, b) =>
              a.updatedAt === b.updatedAt
                ? String(b.id).localeCompare(String(a.id))
                : String(b.updatedAt).localeCompare(String(a.updatedAt)),
            );
          if (items.length) {
            setChats(items);
            setNextCursor(null);
            nextCursorRef.current = null;
            setChatsError(null);
            seedFromParticipants(items.flatMap((c) => c.participants || []));
            return;
          }
        }
        setChatsError(errorText(err));
      } finally {
        setChatsLoading(false);
        setChatsLoadingMore(false);
      }
    },
    [resolveUsers, knownChatIds, seedFromParticipants],
  );

  useEffect(() => {
    if (user) loadChats();
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [user?.id]);

  // #548: свои имена/фото контактов — при входе и смене аккаунта (под другим — свои, не чужие).
  useEffect(() => {
    setContactOv({});
    if (!user?.id) return undefined;
    let alive = true;
    api.contactOverrides().then((list) => alive && setContactOv(overridesMap(list))).catch(() => {});
    return () => { alive = false; };
  }, [user?.id]);

  // #540: папки чатов. Состояние живёт на сервере — переживает перезагрузку; при входе
  // грузим список, после своих действий перечитываем (chatCount/сортировка всегда свежие).
  const refreshFolders = useCallback(async () => {
    try {
      const list = await api.chatFolders();
      setFolders(sortFolders(Array.isArray(list) ? list : []));
    } catch {
      // Папки — не критично: без них список просто без вкладок (как при ошибке сети на Android).
    }
  }, []);

  useEffect(() => {
    if (user) refreshFolders();
    else {
      setFolders([]);
      setSelectedFolder(null);
    }
  }, [user?.id, refreshFolders]);

  /** Выбранная вкладка живуча: если папку удалили (на другом устройстве) — возвращаемся в «Все». */
  useEffect(() => {
    setSelectedFolder((prev) => ensureSelectionAlive(folders, prev));
  }, [folders]);

  // #544: обои чатов. Личные фоны живут на сервере (GET /api/users/me/backgrounds);
  // при входе грузим список, на user.updated с других устройств — перечитываем.
  const refreshBackgrounds = useCallback(async () => {
    try {
      const list = await api.backgrounds();
      setChatBackgrounds(Array.isArray(list) ? list : []);
    } catch {
      // Обои — не критично: при сбое чат просто остаётся без фона.
    }
  }, []);

  useEffect(() => {
    if (user) refreshBackgrounds();
    else setChatBackgrounds([]);
  }, [user?.id, refreshBackgrounds]);

  // #544: фон открытого чата — приоритет: свой личный (по chatId) → админский
  // (wallpaper в ChatResponse, если участник не скрыл) → глобальный личный.
  const chatBgSpec = useMemo(() => {
    if (!selectedChatId) return null;
    const personal = chatBackgrounds.find((b) => b.chatId === selectedChatId)?.spec;
    const global = chatBackgrounds.find((b) => !b.chatId)?.spec;
    return resolveChatBackground({
      personalSpec: personal,
      adminSpec: chatDetail?.wallpaperHidden ? null : chatDetail?.wallpaper,
      globalSpec: global,
    });
  }, [chatBackgrounds, selectedChatId, chatDetail]);

  // #544: картинка фона — качаем тем же загрузчиком вложений (Bearer), blur/dim
  // запекаем в canvas (prepareBackgroundBlob), отдаём как background-image ленты.
  const bgImageId = chatBgSpec?.type === 'image' ? chatBgSpec.attachmentId : null;
  const bgBlur = chatBgSpec?.type === 'image' ? chatBgSpec.blur : 0;
  const bgDim = chatBgSpec?.dim || 0;
  useEffect(() => {
    if (!bgImageId) {
      setBgImageUrl(null);
      return undefined;
    }
    let cancelled = false;
    let createdUrl = null;
    (async () => {
      try {
        const blob = await api.downloadAttachmentBlob(bgImageId);
        const url = await prepareBackgroundBlob(blob, bgBlur, bgDim);
        if (cancelled) {
          URL.revokeObjectURL(url);
          return;
        }
        createdUrl = url;
        setBgImageUrl(url);
      } catch {
        if (!cancelled) setBgImageUrl(null);
      }
    })();
    return () => {
      cancelled = true;
      if (createdUrl) URL.revokeObjectURL(createdUrl);
    };
  }, [bgImageId, bgBlur, bgDim]);

  // Стиль области сообщений: до загрузки картинки (image) фон не трогаем — null.
  const chatBgStyle = useMemo(
    () => backgroundStyle(chatBgSpec, chatBgSpec?.type === 'image' ? bgImageUrl : null),
    [chatBgSpec, bgImageUrl],
  );

  const createFolder = async (title) => {
    const clean = normalizeFolderTitle(title);
    if (!clean) {
      showToast('Введите название папки');
      return;
    }
    if (folders.length >= FOLDER_LIMIT) {
      showToast(`Можно создать не больше ${FOLDER_LIMIT} папок`);
      return;
    }
    setFolderBusy(true);
    try {
      await api.createChatFolder({ title: clean });
      await refreshFolders();
      showToast(`Папка «${clean}» создана`);
      return true;
    } catch (err) {
      showToast(errorText(err));
      return false;
    } finally {
      setFolderBusy(false);
    }
  };

  const renameFolder = async (folderId, title) => {
    const clean = normalizeFolderTitle(title);
    if (!clean) {
      showToast('Введите название папки');
      return false;
    }
    setFolderBusy(true);
    try {
      await api.updateChatFolder(folderId, { title: clean });
      await refreshFolders();
      showToast('Папка переименована');
      return true;
    } catch (err) {
      showToast(errorText(err));
      return false;
    } finally {
      setFolderBusy(false);
    }
  };

  const deleteFolder = async (folder) => {
    setFolderBusy(true);
    try {
      await api.deleteChatFolder(folder.id);
      const rest = folders.filter((f) => f.id !== folder.id);
      setFolders(rest);
      setSelectedFolder((prev) => ensureSelectionAlive(rest, prev));
      // Бэк обнулил chatFolderId у чатов — перечитываем список, чтобы они попали в «Без папки» (#600 ревью)
      loadChats().catch(() => {});
      showToast(`Папка «${folder.title}» удалена — чаты остались в «Все»`);
    } catch (err) {
      showToast(errorText(err));
    } finally {
      setFolderBusy(false);
    }
  };

  /** Перенос чата в папку (folderId) или «Без папки» (null) — PATCH /api/chats/{chatId}/folder. */
  const assignChatFolderAction = async (chatId, folderId) => {
    setFolderPickerChatId(null);
    setFolderBusy(true);
    try {
      const updated = await api.assignChatFolder(chatId, folderId);
      if (updated?.id) setChats((prev) => prev.map((c) => (c.id === updated.id ? { ...c, ...updated } : c)));
      refreshFolders().catch(() => {}); // chatCount на вкладках
    } catch (err) {
      showToast(errorText(err));
    } finally {
      setFolderBusy(false);
    }
  };

  /** Закрепить/открепить чат (PUT/DELETE /api/chats/{chatId}/pin; лимит — err_pin_limit из api.js). */
  const togglePinChatAction = async (chat) => {
    setChatMenu(null);
    try {
      const updated = chat.pinnedAt ? await api.unpinChat(chat.id) : await api.pinChat(chat.id);
      if (updated?.id) setChats((prev) => prev.map((c) => (c.id === updated.id ? { ...c, ...updated } : c)));
      // Перечитываем список: закреплённые сервер держит сверху (порядок вкладок зависит от этого).
      loadChats().catch(() => {});
      showToast(chat.pinnedAt ? 'Чат откреплён' : 'Чат закреплён');
    } catch (err) {
      showToast(errorText(err));
    }
  };

  const openChatMenu = (e, chat) => {
    e.stopPropagation();
    e.preventDefault();
    setChatMenu({ chatId: chat.id, x: e.clientX, y: e.clientY });
  };

  // --- #544: обои чатов ---

  /** Сохранить личный фон: scope 'chat' — свой для чата, 'default' — общий. Возвращает успех для модалки. */
  const saveChatBackgroundAction = async (scope, spec) => {
    const target = scope === 'default' ? 'default' : bgEditor?.chatId;
    if (!target) return false;
    setBgBusy(true);
    try {
      await api.setBackground(target, specToString(spec));
      await refreshBackgrounds();
      showToast(scope === 'default' ? 'Фон задан для всех чатов' : 'Фон чата задан');
      return true;
    } catch (err) {
      showToast(errorText(err));
      return false;
    } finally {
      setBgBusy(false);
    }
  };

  /** Сбросить личный фон: чат — вернётся общий, общий — фон темы. */
  const resetChatBackgroundAction = async (scope) => {
    const target = scope === 'default' ? 'default' : bgEditor?.chatId;
    if (!target) return false;
    setBgBusy(true);
    try {
      await api.resetBackground(target);
      await refreshBackgrounds();
      showToast('Фон сброшен');
      return true;
    } catch (err) {
      showToast(errorText(err));
      return false;
    } finally {
      setBgBusy(false);
    }
  };

  /** Админский фон чата «для всех участников» (#405; OWNER/ADMIN). */
  const setChatWallpaperAction = async (chatId, spec) => {
    setBgBusy(true);
    try {
      await api.setChatWallpaper(chatId, specToString(spec));
      await refreshChatDetail(chatId);
      showToast('Фон задан для всех участников');
      return true;
    } catch (err) {
      showToast(errorText(err));
      return false;
    } finally {
      setBgBusy(false);
    }
  };

  const resetChatWallpaperAction = async (chatId) => {
    setBgBusy(true);
    try {
      await api.resetChatWallpaper(chatId);
      await refreshChatDetail(chatId);
      showToast('Фон чата убран');
      return true;
    } catch (err) {
      showToast(errorText(err));
      return false;
    } finally {
      setBgBusy(false);
    }
  };

  /** Скрыть/вернуть админский фон чата у себя (PUT /api/chats/{chatId}/wallpaper/hidden). */
  const toggleWallpaperHiddenAction = async (chatId, hidden) => {
    setBgBusy(true);
    try {
      await api.setChatWallpaperHidden(chatId, hidden);
      await refreshChatDetail(chatId);
      showToast(hidden ? 'Фон чата скрыт у вас' : 'Фон чата возвращён');
    } catch (err) {
      showToast(errorText(err));
    } finally {
      setBgBusy(false);
    }
  };

  const markRead = useCallback(async (chatId) => {
    try {
      await api.post(`/api/chats/${chatId}/read`, {});
      setChats((prev) => prev.map((c) => (c.id === chatId ? { ...c, unreadCount: 0 } : c)));
    } catch {
      // Прочитанность не критична: счётчик поправит следующая загрузка списка.
    }
  }, []);

  // #539: свой typing — POST /api/chats/{chatId}/typing при вводе, не чаще раза в 4 с (троттлинг по чату).
  const notifyTyping = useCallback((chatId, text) => {
    if (!chatId || !text?.trim()) return;
    const now = Date.now();
    if (now - (typingSentAtRef.current[chatId] || 0) < TYPING_SEND_INTERVAL_MS) return;
    typingSentAtRef.current[chatId] = now;
    api.post(`/api/chats/${chatId}/typing`).catch(() => {
      // «Печатает…» — не критично: при сбое собеседник просто его не увидит.
    });
  }, []);

  // #539: снять индикатор чата (закрытие чата, отправка сообщения — свой ввод закончен).
  const clearChatTyping = useCallback((chatId) => {
    if (!chatId) return;
    setTypingMap((prev) => {
      if (!prev[chatId]) return prev;
      const next = { ...prev };
      delete next[chatId];
      return next;
    });
    delete typingSentAtRef.current[chatId];
  }, []);

  // #578: список тем форума (General первой); тихо обновляет, если чат всё ещё открыт.
  const loadTopics = useCallback(async (chatId) => {
    setTopicsLoading(true);
    setTopicsError(null);
    try {
      const list = await api.listTopics(chatId);
      if (selectedChatIdRef.current !== chatId) return;
      topicsRef.current = list || [];
      setTopics(list || []);
      // Актуализируем открытую тему (закрыта/переименована); удалённая — назад к списку.
      const open = activeTopicRef.current;
      if (open) {
        const fresh = (list || []).find((t) => t.id === open.id);
        activeTopicRef.current = fresh || null;
        setActiveTopic(fresh || null);
      }
    } catch (err) {
      if (selectedChatIdRef.current === chatId) setTopicsError(errorText(err));
    } finally {
      if (selectedChatIdRef.current === chatId) setTopicsLoading(false);
    }
  }, []);

  const fetchAfter = useCallback(async (chatId) => {
    const current = messagesRef.current;
    const last = current[current.length - 1];
    const qs = new URLSearchParams({ limit: '100' });
    if (last?.createdAt) qs.set('after', last.createdAt);
    const page = await api.get(`/api/chats/${chatId}/messages?${qs.toString()}${topicQuery(activeTopicRef.current)}`);
    const incoming = page.items || [];
    if (incoming.length) {
      const nearBottom = (() => {
        const el = messagesScrollRef.current;
        if (!el) return true;
        return el.scrollHeight - el.scrollTop - el.clientHeight < 240;
      })();
      applyMessages((prev) => mergeMessages(prev, incoming));
      resolveUsers(incoming.map((m) => m.senderId));
      if (nearBottom) scrollMessagesToBottom();
    }
    return incoming;
  }, [applyMessages, resolveUsers, scrollMessagesToBottom]);

  const refreshChatsSoon = useCallback(() => {
    clearTimeout(chatsRefreshTimerRef.current);
    chatsRefreshTimerRef.current = setTimeout(() => loadChats(), 350);
  }, [loadChats]);

  const openChat = useCallback(
    async (chatId) => {
      rememberChatId(chatId);
      selectedChatIdRef.current = chatId;
      setSelectedChatId(chatId);
      setShowInfo(false);
      setEditingId(null);
      setReplyTo(null);
      setMsgMenu(null);
      setComposerError(null);
      setMessagesError(null);
      applyMessages([]);
      setChatDetail(null);
      activeTopicRef.current = null;
      topicsRef.current = [];
      setActiveTopic(null);
      setTopics([]);
      setTopicsError(null);
      setHasMoreOlder(false);
      setMessagesLoading(true);
      try {
        const detail = await api.get(`/api/chats/${chatId}`);
        if (selectedChatIdRef.current !== chatId) return;
        setChatDetail(detail);
        seedFromParticipants(detail.participants || []);
        if (detail.forum) {
          // #578: форум — сначала список тем, лента грузится при открытии темы.
          setChats((prev) => prev.map((c) => (c.id === chatId ? { ...c, forum: detail.forum, pinnedMessage: detail.pinnedMessage } : c)));
          loadTopics(chatId);
          return;
        }
        const history = await api.get(`/api/chats/${chatId}/messages?limit=${PAGE_LIMIT}`);
        if (selectedChatIdRef.current !== chatId) return;
        const items = history.items || [];
        applyMessages(items);
        setHasMoreOlder(items.length >= PAGE_LIMIT);
        resolveUsers(items.map((m) => m.senderId));
        setChats((prev) => prev.map((c) => (c.id === chatId ? { ...detail, unreadCount: 0 } : c)));
        await markRead(chatId);
        scrollMessagesToBottom();
      } catch (err) {
        if (selectedChatIdRef.current === chatId) setMessagesError(errorText(err));
      } finally {
        if (selectedChatIdRef.current === chatId) setMessagesLoading(false);
      }
    },
    [applyMessages, loadTopics, markRead, rememberChatId, resolveUsers, scrollMessagesToBottom, seedFromParticipants],
  );

  // #578: открыть тему — GET messages?topicId=, POST topics/{id}/read.
  const openTopic = useCallback(
    async (topic) => {
      const chatId = selectedChatIdRef.current;
      if (!chatId) return;
      activeTopicRef.current = topic;
      setActiveTopic(topic);
      setReplyTo(null);
      setEditingId(null);
      setMessagesError(null);
      applyMessages([]);
      setHasMoreOlder(false);
      setMessagesLoading(true);
      try {
        const history = await api.get(`/api/chats/${chatId}/messages?limit=${PAGE_LIMIT}${topicQuery(topic)}`);
        if (selectedChatIdRef.current !== chatId || activeTopicRef.current?.id !== topic.id) return;
        const items = history.items || [];
        applyMessages(items);
        setHasMoreOlder(items.length >= PAGE_LIMIT);
        resolveUsers(items.map((m) => m.senderId));
        scrollMessagesToBottom();
        api.readTopic(chatId, topic.id).then(() => loadTopics(chatId)).catch(() => {});
      } catch (err) {
        if (selectedChatIdRef.current === chatId) setMessagesError(errorText(err));
      } finally {
        if (selectedChatIdRef.current === chatId) setMessagesLoading(false);
      }
    },
    [applyMessages, loadTopics, resolveUsers, scrollMessagesToBottom],
  );

  const backToTopics = useCallback(() => {
    const chatId = selectedChatIdRef.current;
    activeTopicRef.current = null;
    setActiveTopic(null);
    applyMessages([]);
    setReplyTo(null);
    setEditingId(null);
    setMessagesError(null);
    if (chatId) loadTopics(chatId);
  }, [applyMessages, loadTopics]);

  const closeChat = useCallback(() => {
    clearChatTyping(selectedChatIdRef.current); // #539: при закрытии чата индикатор гаснет
    activeTopicRef.current = null;
    setActiveTopic(null);
    setTopics([]);
    selectedChatIdRef.current = null;
    setSelectedChatId(null);
    setChatDetail(null);
    setShowInfo(false);
    setEditingId(null);
    setReplyTo(null);
    setMsgMenu(null);
  }, [clearChatTyping]);

  // --- Presence (#93): online, только пока вкладка видима; фоновый SSE его не держит ---
  useEffect(() => {
    if (!user || !accessToken) return undefined;
    let timer = null;
    const ping = () => api.presenceOn().catch(() => {});
    const off = () => api.presenceOff().catch(() => {});
    const sync = () => {
      if (document.visibilityState === 'visible') {
        ping();
        if (!timer) timer = setInterval(ping, 60000);
      } else {
        if (timer) {
          clearInterval(timer);
          timer = null;
        }
        off();
      }
    };
    sync();
    document.addEventListener('visibilitychange', sync);
    return () => {
      document.removeEventListener('visibilitychange', sync);
      if (timer) clearInterval(timer);
      off();
    };
  }, [user, accessToken]);

  // #539: прореживание просроченных «печатает…» — тик раз в секунду, пока карта непуста.
  useEffect(() => {
    const hasActive = Object.values(typingMap).some((byUser) =>
      Object.values(byUser).some((until) => until > Date.now()),
    );
    if (!hasActive) return undefined;
    const timer = setInterval(() => {
      setTypingMap((prev) => {
        const now = Date.now();
        let changed = false;
        const next = {};
        for (const [chatId, byUser] of Object.entries(prev)) {
          const alive = Object.entries(byUser).filter(([, until]) => until > now);
          if (alive.length !== Object.keys(byUser).length) changed = true;
          if (alive.length) next[chatId] = Object.fromEntries(alive);
        }
        return changed ? next : prev;
      });
    }, 1000);
    return () => clearInterval(timer);
  }, [typingMap]);

  // --- SSE: подписка на notification-процессе (прокси /api/events/stream -> :8081) ---
  useEffect(() => {
    if (!user || !accessToken) return undefined;
    const url = `/api/events/stream?access_token=${encodeURIComponent(accessToken)}`;
    const source = new EventSource(url);
    setSseConnected(false);

    const handleNotification = (event) => {
      let data = null;
      try {
        data = JSON.parse(event.data);
      } catch {
        data = null;
      }
      const chatId = data?.chatId;
      // #635: звук входящего сообщения — только по notification.created получателя,
      // с учётом замьюченного чата и настройки notifySound.
      if (event.type === 'notification.created' && data?.type === 'message.created' &&
          data?.recipientId === user?.id && !data?.muted && data?.messageId) {
        playSound('receive', chatsRef.current.find((c) => c.id === chatId)?.notifySound);
      }
      if (chatId) rememberChatId(chatId);
      if (chatId && chatId === selectedChatIdRef.current) {
        if (forumRef.current) {
          // #578: форум — сообщения темы тянем с фильтром topicId, прочтение — по теме; список тем обновляем.
          const open = activeTopicRef.current;
          if (open) {
            fetchAfter(chatId)
              .then(() => api.readTopic(chatId, open.id))
              .catch(() => {});
          }
          loadTopics(chatId);
        } else {
          fetchAfter(chatId)
            .then(() => markRead(chatId))
            .catch(() => {});
        }
      }
      refreshChatsSoon();
    };

    // #538: message.updated/deleted — тело не приходит, подтягиваем одно сообщение по REST.
    const handleMessageUpdated = (event) => {
      let data = null;
      try {
        data = JSON.parse(event.data);
      } catch {
        data = null;
      }
      const chatId = data?.chatId;
      const messageId = data?.messageId;
      if (!chatId || !messageId || chatId !== selectedChatIdRef.current) return;
      api
        .getMessage(chatId, messageId)
        .then((updated) => {
          if (selectedChatIdRef.current !== chatId) return;
          applyMessages((prev) => prev.map((m) => (m.id === messageId ? updated : m)));
        })
        .catch(() => {});
    };

    // #538: chat.updated — закрепление/снятие сообщения и прочие изменения чата:
    // для открытого чата перечитываем детали (полоса закреплённого сообщения).
    const handleChatUpdated = (event) => {
      let data = null;
      try {
        data = JSON.parse(event.data);
      } catch {
        data = null;
      }
      const chatId = data?.chatId;
      if (!chatId || chatId !== selectedChatIdRef.current) return;
      refreshChatDetail(chatId);
    };

    // #578: chat.topics — темы изменились (создание/правка/удаление/вкл-выкл форума): перечитываем.
    const handleChatTopics = async (event) => {
      let data = null;
      try {
        data = JSON.parse(event.data);
      } catch {
        data = null;
      }
      const chatId = data?.chatId;
      if (!chatId || chatId !== selectedChatIdRef.current) return;
      const detail = await refreshChatDetail(chatId);
      if (!detail || selectedChatIdRef.current !== chatId) return;
      if (detail.forum) {
        loadTopics(chatId);
      } else if (activeTopicRef.current || forumRef.current) {
        // Форум выключили: сбрасываем тему и перечитываем общую ленту.
        activeTopicRef.current = null;
        forumRef.current = false;
        setActiveTopic(null);
        setTopics([]);
        try {
          const history = await api.get(`/api/chats/${chatId}/messages?limit=${PAGE_LIMIT}`);
          if (selectedChatIdRef.current !== chatId) return;
          const items = history.items || [];
          applyMessages(items);
          setHasMoreOlder(items.length >= PAGE_LIMIT);
          resolveUsers(items.map((m) => m.senderId));
          scrollMessagesToBottom();
        } catch {
          // Лента подтянется при повторном открытии чата.
        }
      }
    };

    // #539: chat.typing — «печатает…»: запоминаем автора до момента. Своё не показываем себе
    // (бэк автору не шлёт, но страхуемся на случай дубля события с наших других устройств).
    const handleTyping = (event) => {
      let data = null;
      try {
        data = JSON.parse(event.data);
      } catch {
        return;
      }
      const chatId = data?.chatId;
      const actorId = data?.actorId;
      if (!chatId || !actorId || actorId === userRef.current?.id) return;
      setTypingMap((prev) => ({
        ...prev,
        [chatId]: { ...(prev[chatId] || {}), [actorId]: Date.now() + TYPING_TTL_MS },
      }));
      // В группах имя автора берём из профилей — подтягиваем, если ещё не в кэше.
      resolveUsers([actorId]);
    };

    // #544: user.updated — пользователь сменил настройки на другом устройстве
    // (обои чатов, профиль): перечитываем личные фоны (тело: { type, chatId, actorId, … }).
    const handleUserUpdated = (event) => {
      let data = null;
      try {
        data = JSON.parse(event.data);
      } catch {
        return;
      }
      if (data?.actorId && data.actorId !== userRef.current?.id) return;
      refreshBackgrounds();
    };

    // #632: chat.read — собеседник дочитал чат. Событие несёт только chatId и границу
    // прочтения, поэтому подтягиваем уже показанные сообщения и переносим в них
    // read-поля, не затирая локальные (ещё не подтверждённые сервером) сообщения.
    const handleChatRead = (event) => {
      let data = null;
      try {
        data = JSON.parse(event.data);
      } catch {
        return;
      }
      const chatId = data?.chatId;
      if (!chatId) return;
      refreshChatsSoon();
      if (chatId !== selectedChatIdRef.current) return;
      const limit = Math.max(PAGE_LIMIT, messagesRef.current?.length || 0);
      api.get(`/api/chats/${chatId}/messages?limit=${limit}`)
        .then((page) => {
          if (selectedChatIdRef.current !== chatId) return;
          const byId = new Map((page.items || []).map((m) => [m.id, m]));
          applyMessages((prev) => prev.map((m) => {
            const fresh = byId.get(m.id);
            if (!fresh) return m;
            if (m.readByMe === fresh.readByMe && m.readCount === fresh.readCount &&
                m.isReadByAll === fresh.isReadByAll) return m;
            return {
              ...m,
              readByMe: fresh.readByMe,
              readCount: fresh.readCount,
              isReadByAll: fresh.isReadByAll,
            };
          }));
          // Строка списка чатов обновляется сразу, без ожидания полного перечитывания списка.
          setChats((prev) => prev.map((c) => {
            if (c.id !== chatId || !c.lastMessage) return c;
            const fresh = byId.get(c.lastMessage.id);
            if (!fresh) return c;
            return {
              ...c,
              lastMessage: {
                ...c.lastMessage,
                readByMe: fresh.readByMe,
                readCount: fresh.readCount,
                isReadByAll: fresh.isReadByAll,
              },
            };
          }));
        })
        .catch(() => {
          // Галочки догонит ближайшее обновление списка/чата.
        });
    };

    source.addEventListener('connected', () => setSseConnected(true));
    source.addEventListener('notification.created', handleNotification);
    source.addEventListener('message.created', handleNotification);
    // #538: правка/удаление сообщений и закреплённое сообщение — обновляем по событию.
    source.addEventListener('message.updated', handleMessageUpdated);
    source.addEventListener('message.deleted', handleMessageUpdated);
    source.addEventListener('chat.updated', handleChatUpdated);
    source.addEventListener('chat.topics', handleChatTopics);
    source.addEventListener('chat.typing', handleTyping);
    source.addEventListener('chat.read', handleChatRead);
    source.addEventListener('user.updated', handleUserUpdated);
    source.onopen = () => setSseConnected(true);
    source.onerror = () => setSseConnected(false);

    return () => {
      source.close();
      setSseConnected(false);
    };
  }, [user?.id, accessToken, fetchAfter, markRead, refreshChatsSoon, rememberChatId, applyMessages, refreshChatDetail, resolveUsers, loadTopics, scrollMessagesToBottom, refreshBackgrounds]);

  // Presence не приходит по SSE отдельным событием: online/lastSeenAt других
  // пользователей обновляем перечитыванием списка чатов и открытого чата раз в 60 с
  // (серверный TTL ключа — 90 с, продлевается нашим SSE-heartbeat).
  useEffect(() => {
    if (!user?.id) return undefined;
    const timer = setInterval(async () => {
      loadChats().catch(() => {});
      refreshFolders().catch(() => {}); // #540: папки с других устройств подтягиваются вместе со списком
      const chatId = selectedChatIdRef.current;
      if (!chatId) return;
      try {
        const detail = await api.get(`/api/chats/${chatId}`);
        if (selectedChatIdRef.current !== chatId) return;
        setChatDetail(detail);
        seedFromParticipants(detail.participants || []);
        setChats((prev) =>
          prev.map((c) => (c.id === chatId ? { ...detail, unreadCount: c.unreadCount } : c)),
        );
      } catch {
        // Тихо: следующее обновление списка покажет ошибку, если таковая стойкая.
      }
    }, 60000);
    return () => clearInterval(timer);
  }, [user?.id, loadChats, refreshFolders, seedFromParticipants]);

  // Fallback-поллинг, пока SSE недоступен (например, прокси оборвал поток).
  useEffect(() => {
    if (!user || sseConnected) return undefined;
    const timer = setInterval(() => {
      const chatId = selectedChatIdRef.current;
      if (chatId) {
        fetchAfter(chatId)
          .then(() => markRead(chatId))
          .catch(() => {});
      }
      loadChats().catch(() => {});
    }, 8000);
    return () => clearInterval(timer);
  }, [user?.id, sseConnected, fetchAfter, markRead, loadChats]);

  // Поиск участника по @nickname для OWNER беседы (дебаунс, пустой запрос не шлём).
  useEffect(() => {
    const q = addParticipantQuery.trim();
    if (q.replace(/^@/, '').trim().length < 1) {
      setAddParticipantResults([]);
      setAddParticipantSearching(false);
      setAddParticipantSearchError(null);
      return undefined;
    }
    setAddParticipantSearching(true);
    const seq = ++addParticipantSearchSeqRef.current;
    const timer = setTimeout(async () => {
      try {
        const results = await api.searchUsers(q);
        if (seq !== addParticipantSearchSeqRef.current) return;
        setAddParticipantResults(results);
        setAddParticipantSearchError(null);
        seedUsers(results);
      } catch (err) {
        if (seq !== addParticipantSearchSeqRef.current) return;
        setAddParticipantResults([]);
        setAddParticipantSearchError(errorText(err));
      } finally {
        if (seq === addParticipantSearchSeqRef.current) setAddParticipantSearching(false);
      }
    }, 300);
    return () => clearTimeout(timer);
  }, [addParticipantQuery, seedUsers]);

  // --- Сообщения ---

  const loadOlder = async () => {
    const chatId = selectedChatId;
    const first = messagesRef.current[0];
    if (!chatId || !first || loadingOlder) return;
    const el = messagesScrollRef.current;
    const prevHeight = el?.scrollHeight || 0;
    const prevTop = el?.scrollTop || 0;
    setLoadingOlder(true);
    try {
      const qs = new URLSearchParams({ limit: String(PAGE_LIMIT), before: first.createdAt });
      const page = await api.get(`/api/chats/${chatId}/messages?${qs.toString()}${topicQuery(activeTopicRef.current)}`);
      const items = page.items || [];
      applyMessages((prev) => mergeMessages(items, prev));
      setHasMoreOlder(items.length >= PAGE_LIMIT);
      resolveUsers(items.map((m) => m.senderId));
      requestAnimationFrame(() => {
        const node = messagesScrollRef.current;
        if (node) node.scrollTop = prevTop + (node.scrollHeight - prevHeight);
      });
    } catch (err) {
      setMessagesError(errorText(err));
    } finally {
      setLoadingOlder(false);
    }
  };

  // #634: клиент не фильтрует вложения по типу/размеру — ограничения задаёт сервер,
  // его ошибки приходят в composerError и показываются пользователю.
  const addFiles = (fileList) => {
    const files = [...(fileList || [])];
    if (!files.length) return;
    const accepted = files.map((file) => ({
      key: `${Date.now()}-${Math.random().toString(36).slice(2)}`,
      file,
      attachmentId: null,
      status: 'ready',
    }));
    setPendingFiles((prev) => [...prev, ...accepted]);
  };

  const removePending = async (key) => {
    const item = pendingFiles.find((p) => p.key === key);
    setPendingFiles((prev) => prev.filter((p) => p.key !== key));
    if (item?.attachmentId) {
      try {
        await api.del(`/api/attachments/${item.attachmentId}`);
      } catch {
        // Неподключённое вложение можно удалить и позже из UI отправки.
      }
    }
  };

  // --- #463: эмодзи ---
  useLayoutEffect(() => {
    if (caretToRef.current != null && draftRef.current) {
      const c = caretToRef.current;
      caretToRef.current = null;
      draftRef.current.setSelectionRange(c, c);
      setCaret(c);
    }
  }, [draft]);

  const setEmojiPref = (name, value) => {
    saveEmojiPref(name, value);
    setEmojiPrefs((p) => ({ ...p, [name]: value }));
  };

  const emojiSuggestions = useMemo(() => {
    if (!emojiPrefs.suggest || !emojiData.dict) return null;
    const t = triggerBeforeCursor(draft, caret);
    return t ? { t, items: rankEmoji(emojiData.dict, t, emojiRecents, emojiData.customs, 20) } : null;
  }, [draft, caret, emojiPrefs.suggest, emojiData.dict, emojiData.customs, emojiRecents]);

  /** Заменяет диапазон draft[from, to) текстом и ставит курсор после него. */
  const replaceDraftRange = (from, to, text) => {
    caretToRef.current = from + text.length;
    setDraft((d) => d.slice(0, from) + text + d.slice(to));
    draftRef.current?.focus();
  };

  const insertAtCursor = (text, emoji) => {
    const el = draftRef.current;
    const from = el ? el.selectionStart : draft.length;
    const to = el ? el.selectionEnd : draft.length;
    replaceDraftRange(from, to, text);
    if (emoji) setEmojiRecents((r) => pushRecent(r, emoji));
  };

  const pickSuggestion = (s) => {
    const { t } = emojiSuggestions;
    if (s.type === 'standard') {
      const entry = emojiData.dict.find((e) => e.emoji === s.emoji);
      const ch = entry ? withTone(entry, emojiPrefs.tone) : s.emoji;
      replaceDraftRange(t.start, t.end, ch);
      setEmojiRecents((r) => pushRecent(r, s.emoji));
    } else {
      replaceDraftRange(t.start, t.end, customEmojiToken({ id: s.item.stickerId, emojis: s.item.emojis }, s.item.packId));
    }
  };

  const onDraftChange = (e) => {
    const value = e.target.value;
    const cursor = e.target.selectionStart;
    // #498: автозамена только при вводе пробела — не на Backspace и не при смене курсора
    if (emojiPrefs.autoReplace && emojiData.dict && isSpaceTyped(draft, value, cursor)) {
      const r = autoReplaceRanges(value, emojiData.dict, cursor - 1).at(-1);
      if (r) {
        const replaced = value.slice(0, r[0]) + r[2] + value.slice(r[1]);
        caretToRef.current = cursor - (r[1] - r[0]) + r[2].length;
        setDraft(replaced);
        notifyTyping(selectedChatIdRef.current, replaced); // #539
        return;
      }
    }
    setDraft(value);
    setCaret(cursor);
    notifyTyping(selectedChatIdRef.current, value); // #539: троттлинг — внутри notifyTyping
  };

  // --- #693: боты (значки, inline-кнопки, reply-клавиатура, команды, inline-режим, deep-link) ---
  // Всё включается только при features().bots; при false — запросов к bot-commands/inline нет.
  const [botsEnabled, setBotsEnabled] = useState(false);
  const [botBusy, setBotBusy] = useState(null); // { messageId, key } — спиннер callback-кнопки
  const [pendingBot, setPendingBot] = useState(() => {
    const link = parseBotPath(window.location.pathname, window.location.search);
    if (link) rememberPendingBot(link);
    return link || readPendingBot();
  });
  const [startPayload, setStartPayload] = useState(null); // { chatId, payload } из deep-link
  const [commandsOpen, setCommandsOpen] = useState(false);
  const [cmdHintClosed, setCmdHintClosed] = useState(false); // Esc закрыл подсказки по «/»
  const [botsKnown, setBotsKnown] = useState(false);
  const [cmdVersion, setCmdVersion] = useState(0);
  const cmdCacheRef = useRef(new Map()); // chatId -> команды
  const [kbHiddenFor, setKbHiddenFor] = useState(null); // messageId скрытой клавиатуры
  const [inlineClosed, setInlineClosed] = useState(false);
  const [inlinePicker, setInlinePicker] = useState(null); // { botUsername, query } — выбор чата для switch_inline_query

  useEffect(() => {
    let dead = false;
    api.features().then((f) => { if (!dead) { setBotsEnabled(!!f.bots); setBotsKnown(true); } });
    return () => { dead = true; };
  }, []);

  const hasBotPeer = (chat) => (chat?.participants || []).some((p) => p.userId !== meId && isBotUser(usersById[p.userId] || p));
  const chatIsPrivateBot = chatDetail?.type === 'DIRECT' && hasBotPeer(chatDetail);
  const chatHasBot = botsEnabled && (chatDetail?.type === 'DIRECT' || chatDetail?.type === 'GROUP') && hasBotPeer(chatDetail);

  const ensureCommands = useCallback(async (chatId) => {
    if (cmdCacheRef.current.has(chatId)) return;
    cmdCacheRef.current.set(chatId, []);
    try {
      const list = await api.botCommands(chatId);
      cmdCacheRef.current.set(chatId, Array.isArray(list) ? list : []);
    } catch {
      cmdCacheRef.current.delete(chatId);
    }
    setCmdVersion((v) => v + 1);
  }, []);

  const cmdTrigger = chatHasBot && !editingId ? commandTrigger(draft) : null;
  useEffect(() => { if (cmdTrigger === null) setCmdHintClosed(false); }, [cmdTrigger]);
  useEffect(() => {
    if (chatHasBot && selectedChatId && (commandsOpen || cmdTrigger !== null)) ensureCommands(selectedChatId);
  }, [chatHasBot, selectedChatId, commandsOpen, cmdTrigger, ensureCommands]);
  useEffect(() => { setCommandsOpen(false); }, [selectedChatId]);

  const commandItems = (() => {
    if (!chatHasBot) return null;
    void cmdVersion;
    const all = cmdCacheRef.current.get(selectedChatId) || [];
    if (commandsOpen) return all;
    return cmdTrigger !== null && !cmdHintClosed ? filterCommands(all, cmdTrigger) : null;
  })();

  const pickCommand = (cmd) => {
    setCommandsOpen(false);
    setDraft(`${formatCommand(cmd, chatDetail?.type)} `);
    draftRef.current?.focus();
  };

  const inlineTrig = botsEnabled && !editingId ? parseInlineTrigger(draft) : null;
  const inlineActive = !!inlineTrig;
  useEffect(() => { if (!inlineActive) setInlineClosed(false); }, [inlineActive]);

  const activeKb = useMemo(
    () => (chatHasBot ? activeReplyMarkup(messages, (m) => isBotUser(usersById[m.senderId])) : null),
    [chatHasBot, messages, usersById],
  );
  const kbShown = !!activeKb && activeKb.kind === 'keyboard' && kbHiddenFor !== activeKb.messageId;
  const toggleKeyboard = () => setKbHiddenFor(kbShown ? activeKb.messageId : null);

  const showStartCard = botsEnabled && !messagesLoading && !messagesError && chatIsPrivateBot
    && (!messages.length || startPayload?.chatId === selectedChatId);

  /** Отправка готового текста (кнопка reply-клавиатуры, «Начать») — черновик композера не трогает. */
  const sendBotText = async (text) => {
    const chatId = selectedChatId;
    if (!chatId || sending || !text) return false;
    if (chatDetail?.forum) {
      const role = (chatDetail.participants || []).find((p) => p.userId === meId)?.role;
      if (!activeTopic || !canPostInTopic(activeTopic, role, meId)) {
        setComposerError('Тема закрыта: писать могут только автор темы и администраторы');
        return false;
      }
    }
    setSending(true);
    setComposerError(null);
    try {
      const message = await api.post(`/api/chats/${chatId}/messages`, {
        body: text,
        topicId: chatDetail?.forum ? topicIdForSend(activeTopic) : undefined,
      });
      playSound('send', chatsRef.current.find((c) => c.id === chatId)?.notifySound);
      clearChatTyping(chatId);
      applyMessages((prev) => mergeMessages(prev, [message]));
      scrollMessagesToBottom();
      loadChats().catch(() => {});
      if (!chatDetail?.forum) markRead(chatId);
      return true;
    } catch (err) {
      const t = errorText(err);
      setComposerError(t);
      showToast(t);
      return false;
    } finally {
      setSending(false);
    }
  };

  const pressReplyKey = async (text) => {
    const ok = await sendBotText(text);
    if (ok && activeKb?.oneTime) setKbHiddenFor(activeKb.messageId);
  };

  const openBotLink = useCallback((link) => {
    rememberPendingBot(link);
    setPendingBot(link);
  }, []);

  const openExternalUrl = (url) => {
    let parsed = null;
    try { parsed = new URL(url); } catch { /* не абсолютный URL */ }
    const link = parsed && parsed.host === window.location.host ? parseBotPath(parsed.pathname, parsed.search) : null;
    if (link) { openBotLink(link); return; }
    const href = safeUrl(url);
    if (!href) { showToast('Ссылка не поддерживается'); return; }
    if (window.confirm(`Открыть внешнюю ссылку?\n${href}`)) window.open(href, '_blank', 'noopener,noreferrer');
  };

  const pressInlineButton = async (message, action, key) => {
    if (!action) return;
    if (action.type === 'url') { openExternalUrl(action.url); return; }
    if (action.type === 'copy') {
      try { await navigator.clipboard.writeText(action.text); showToast('Скопировано'); } catch { showToast('Не удалось скопировать'); }
      return;
    }
    if (action.type === 'switchInline') {
      const botUsername = usersById[message.senderId]?.username || message.viaBot?.username;
      if (!botUsername) return;
      if (action.currentChat) {
        setDraft(inlineText(botUsername, action.query));
        draftRef.current?.focus();
      } else {
        setInlinePicker({ botUsername, query: action.query });
      }
      return;
    }
    if (action.type !== 'callback' || botBusy) return;
    setBotBusy({ messageId: message.id, key });
    try {
      const out = callbackOutcome(await api.messageCallback(message.chatId || selectedChatId, message.id, action.data));
      if (out.kind === 'toast') showToast(out.text);
      else if (out.kind === 'alert') window.alert(out.text);
      else if (out.kind === 'url') openExternalUrl(out.url);
    } catch (err) {
      showToast(errorText(err));
    } finally {
      setBotBusy(null);
    }
  };

  const pickInlineResult = async (result, queryId) => {
    const chatId = selectedChatId;
    if (!chatId || sending || !queryId) return;
    setSending(true);
    setComposerError(null);
    try {
      const message = await api.inlineSend({
        queryId,
        resultId: result.id,
        chatId,
        topicId: chatDetail?.forum ? topicIdForSend(activeTopic) : undefined,
        replyToMessageId: replyTo?.id,
      });
      setDraft('');
      setReplyTo(null);
      playSound('send', chatsRef.current.find((c) => c.id === chatId)?.notifySound);
      clearChatTyping(chatId);
      applyMessages((prev) => mergeMessages(prev, [message]));
      scrollMessagesToBottom();
      loadChats().catch(() => {});
      if (!chatDetail?.forum) markRead(chatId);
    } catch (err) {
      const t = errorText(err);
      setComposerError(t);
      showToast(t);
    } finally {
      setSending(false);
    }
  };

  // Deep-link /bot/<username>?start=<payload>: найти бота, открыть/создать DIRECT, «Начать» подставит payload.
  useEffect(() => {
    if (!pendingBot || !user || !botsKnown) return undefined;
    if (!botsEnabled) {
      // сервер без ботов: ссылку не обрабатываем, чистим и сообщаем
      clearPendingBot();
      setPendingBot(null);
      if (window.location.pathname.startsWith('/bot/')) window.history.replaceState(null, '', '/');
      showToast('Боты на этом сервере недоступны');
      return undefined;
    }
    let dead = false;
    (async () => {
      try {
        let bot = null;
        try { bot = await api.inlineBot(pendingBot.username); } catch { /* бот без inline — ищем поиском */ }
        let botId = bot?.botId;
        if (!botId) {
          const found = await api.searchUsers(pendingBot.username);
          botId = (found || []).find((u) => (u.username || '').toLowerCase() === pendingBot.username.toLowerCase() && isBotUser(u))?.id;
          if (found?.length) seedUsers(found);
        }
        if (dead) return;
        if (!botId) { showToast(`Бот @${pendingBot.username} не найден`); return; }
        const existing = chatsRef.current.find((c) => c.type === 'DIRECT' && (c.participants || []).some((p) => p.userId === botId));
        if (existing) {
          await openChat(existing.id);
          setStartPayload({ chatId: existing.id, payload: pendingBot.payload });
        } else {
          const chat = await api.post('/api/chats', { type: 'DIRECT', participantIds: [botId] });
          handleChatCreated(chat);
          setStartPayload({ chatId: chat.id, payload: pendingBot.payload });
        }
      } catch (err) {
        if (!dead) showToast(errorText(err));
      } finally {
        if (!dead) {
          clearPendingBot();
          setPendingBot(null);
          if (window.location.pathname.startsWith('/bot/')) window.history.replaceState(null, '', '/');
        }
      }
    })();
    return () => { dead = true; };
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [pendingBot, user?.id, botsEnabled, botsKnown]);

  // Стикер уходит отдельным сообщением: POST messages { stickerId } (как Android ApiClient.sendMessage).
  const sendSticker = async (packId, sticker) => {
    const chatId = selectedChatId;
    if (!chatId || sending) return;
    if (chatDetail?.forum) {
      const role = (chatDetail.participants || []).find((p) => p.userId === meId)?.role;
      if (!activeTopic || !canPostInTopic(activeTopic, role, meId)) {
        setComposerError('Тема закрыта: писать могут только автор темы и администраторы');
        return;
      }
    }
    setSending(true);
    setComposerError(null);
    try {
      const message = await api.post(`/api/chats/${chatId}/messages`, {
        stickerId: sticker.id,
        topicId: chatDetail?.forum ? topicIdForSend(activeTopic) : undefined,
      });
      setStickerRecents((r) => pushStickerRecent(r, pairOf(packId, sticker.id)));
      setEmojiOpen(false);
      playSound('send', chatsRef.current.find((c) => c.id === chatId)?.notifySound); // #635
      clearChatTyping(chatId); // #539: стикер отправлен — индикатор гаснет
      applyMessages((prev) => mergeMessages(prev, [message]));
      scrollMessagesToBottom();
      loadChats().catch(() => {});
      if (!chatDetail?.forum) markRead(chatId);
    } catch (err) {
      const text = errorText(err);
      setComposerError(text);
      showToast(text);
    } finally {
      setSending(false);
    }
  };

  const sendMessage = async () => {
    // #658: в режиме редактирования кнопка/Enter сохраняют изменение, а не шлют новое сообщение.
    if (editingId) { await saveEdit(); return; }
    const body = draft.trim();
    const chatId = selectedChatId;
    // #645: вложение можно отправить и без текста (бэкенд это разрешает: пустая
    // строка допустима, если есть attachments/sticker); пусто — по-прежнему нельзя.
    if (!chatId || sending) return;
    if (!body && !pendingFiles.length) return;
    // #578: в форуме писать можно только в открытую тему; закрытая — автору и OWNER/ADMIN.
    if (chatDetail?.forum) {
      const role = (chatDetail.participants || []).find((p) => p.userId === meId)?.role;
      if (!activeTopic || !canPostInTopic(activeTopic, role, meId)) {
        setComposerError('Тема закрыта: писать могут только автор темы и администраторы');
        return;
      }
    }
    setSending(true);
    setComposerError(null);
    try {
      const attachmentIds = [];
      for (const pending of pendingFiles) {
        let attachmentId = pending.attachmentId;
        if (!attachmentId) {
          setPendingFiles((prev) => prev.map((p) => (p.key === pending.key ? { ...p, status: 'uploading' } : p)));
          const uploaded = await api.uploadAttachment(pending.file);
          attachmentId = uploaded.id;
          setPendingFiles((prev) =>
            prev.map((p) => (p.key === pending.key ? { ...p, attachmentId, status: 'uploaded' } : p)),
          );
        }
        attachmentIds.push(attachmentId);
      }
      const message = await api.post(`/api/chats/${chatId}/messages`, {
        body: body || undefined, // #645: без текста поле не шлём (бэк accepts null)
        attachmentIds: attachmentIds.length ? attachmentIds : undefined,
        replyToMessageId: replyTo?.id, // #538: ответ на сообщение
        topicId: chatDetail?.forum ? topicIdForSend(activeTopic) : undefined, // #578: для General не шлём
      });
      setDraft('');
      setReplyTo(null);
      playSound('send', chatsRef.current.find((c) => c.id === chatId)?.notifySound); // #635
      clearChatTyping(chatId); // #539: отправили — индикатор этого чата гаснет
      setEmojiOpen(false);
      setPendingFiles([]);
      if (fileInputRef.current) fileInputRef.current.value = '';
      applyMessages((prev) => mergeMessages(prev, [message]));
      scrollMessagesToBottom();
      loadChats().catch(() => {});
      if (!chatDetail?.forum) markRead(chatId);
    } catch (err) {
      const text = errorText(err);
      setComposerError(text);
      showToast(text);
      setPendingFiles((prev) => prev.map((p) => ({ ...p, status: p.attachmentId ? 'uploaded' : 'ready' })));
    } finally {
      setSending(false);
    }
  };

  // --- #542: голосовые сообщения ---

  /**
   * Обработчик записи голосового сообщения.
   * Загружает аудио на бэкенд и отправляет сообщение.
   */
  const handleVoiceRecorded = async ({ blob, durationSec, waveform }) => {
    const chatId = selectedChatId;
    if (!chatId || sending) return;

    setSending(true);
    setComposerError(null);

    try {
      // Кодируем waveform в base64 (если есть)
      const waveformBase64 = waveform && waveform.length > 0 ? encodeWaveform(waveform) : null;

      // Создаём File из blob для отправки
      const fileName = `voice_${Date.now()}.webm`;
      const file = new File([blob], fileName, { type: blob.type || 'audio/webm' });

      // Загружаем вложение с параметрами голосового
      const attachment = await api.uploadVoiceAttachment(file, {
        kind: 'VOICE',
        durationSec,
        waveform: waveformBase64,
      });

      // Отправляем сообщение с вложением
      const message = await api.post(`/api/chats/${chatId}/messages`, {
        body: '', // Пустой текст разрешён, если есть вложения
        attachmentIds: [attachment.id],
      });

      clearChatTyping(chatId);
      applyMessages((prev) => mergeMessages(prev, [message]));
      scrollMessagesToBottom();
      loadChats().catch(() => {});
      markRead(chatId);

      showToast('Голосовое сообщение отправлено');
    } catch (err) {
      const text = errorText(err);
      setComposerError(text);
      showToast(`Ошибка отправки голосового: ${text}`);
    } finally {
      setSending(false);
    }
  };

  /**
   * Обработчик отмены записи голосового.
   */
  const handleVoiceCancel = () => {
    // Ничего не делаем - запись уже отменена в компоненте
    // Можно добавить очистку состояния, если нужно
  };

  // --- #543: видеосообщения-«кружки» ---

  /**
   * Обработчик записи видеосообщения.
   * Загружает видео на бэкенд (kind=VIDEO_MESSAGE, durationSec 1-180)
   * и отправляет сообщение. waveform не кодируем — только для VOICE.
   */
  const handleVideoRecorded = async ({ blob, durationSec, mimeType }) => {
    const chatId = selectedChatId;
    if (!chatId || sending) return;

    setSending(true);
    setComposerError(null);

    try {
      const type = blob.type || mimeType || 'video/webm';
      const file = new File([blob], videoMessageFileName(type), { type });

      // Длительность в диапазоне бэкенда 1-180с (Attachment.java)
      const attachment = await api.uploadVideoAttachment(file, {
        durationSec: clampDurationSec(durationSec),
      });

      // Отправляем сообщение с вложением
      const message = await api.post(`/api/chats/${chatId}/messages`, {
        body: '', // Пустой текст разрешён, если есть вложения
        attachmentIds: [attachment.id],
      });

      clearChatTyping(chatId);
      applyMessages((prev) => mergeMessages(prev, [message]));
      scrollMessagesToBottom();
      loadChats().catch(() => {});
      markRead(chatId);

      showToast('Видеосообщение отправлено');
    } catch (err) {
      const text = errorText(err);
      setComposerError(text);
      showToast(`Ошибка отправки видеосообщения: ${text}`);
    } finally {
      setSending(false);
    }
  };

  /**
   * Обработчик отмены записи видеосообщения.
   */
  const handleVideoCancel = () => {
    // Ничего не делаем - запись уже отменена в компоненте
  };

  // --- #578: темы форума ---

  const toggleForum = async () => {
    if (!chatDetail) return;
    try {
      const updated = await api.setForum(chatDetail.id, !chatDetail.forum);
      setChatDetail(updated);
      setChats((prev) => prev.map((c) => (c.id === updated.id ? { ...c, forum: updated.forum } : c)));
      if (updated.forum) {
        loadTopics(updated.id);
      } else {
        // Выключение сохраняет темы; лента снова общая.
        activeTopicRef.current = null;
        setActiveTopic(null);
        setTopics([]);
        openChat(updated.id);
      }
    } catch (err) {
      showToast(errorText(err));
    }
  };

  const topicAction = async (fn) => {
    try {
      await fn();
      if (selectedChatIdRef.current) loadTopics(selectedChatIdRef.current);
    } catch (err) {
      showToast(errorText(err));
    }
  };
  const createTopic = (title) => topicAction(() => api.createTopic(selectedChatId, { title }));
  const renameTopic = (topic) => {
    const title = window.prompt('Название темы', topic.title || '')?.trim();
    if (!title || title === topic.title) return;
    topicAction(() => api.updateTopic(selectedChatId, topic.id, { title }));
  };
  const toggleTopicClosed = (topic) =>
    topicAction(() => api.updateTopic(selectedChatId, topic.id, { closed: !topic.closed }));
  const deleteTopic = (topic) => {
    if (!window.confirm(`Удалить тему «${topic.title}»? Сообщения темы будут удалены.`)) return;
    topicAction(() => api.deleteTopic(selectedChatId, topic.id));
  };

  // #658: редактирование — текст уходит в основное поле ввода (как Telegram),
  // а не в отдельную форму внутри пузыря; сохранение — кнопкой отправки композера.
  const startEdit = (message) => {
    setEditingId(message.id);
    setDraft(message.body || '');
    setReplyTo(null);
    setCaret(0);
    draftRef.current?.focus();
  };

  const cancelEdit = () => {
    setEditingId(null);
    setDraft('');
    setCaret(0);
  };

  const saveEdit = async () => {
    if (!editingId) return false;
    const body = draft.trim();
    if (!body) return false;
    try {
      const updated = await api.editMessage(selectedChatId, editingId, body);
      applyMessages((prev) => prev.map((m) => (m.id === updated.id ? updated : m)));
      cancelEdit();
      return true;
    } catch (err) {
      showToast(errorText(err));
      return false;
    }
  };

  // --- #538: контекстное меню, копирование, закрепление, пересылка ---

  const openMsgMenu = (e, message) => {
    e.preventDefault();
    e.stopPropagation();
    const rect = e.currentTarget.getBoundingClientRect();
    setMsgMenu({
      message,
      x: e.clientX ?? rect.left,
      y: e.clientY ?? rect.bottom + 4,
    });
  };

  // #658: меню сообщений открывается тапом по строке (долгий тап/правый клик убраны).
  // Клики по ссылкам/кнопкам внутри пузыря (цитата ответа, вложения, опросы) меню не вызывают.
  const openMsgMenuTap = (e, message) => {
    if (e.target.closest('a, button, video, audio, input, textarea, select')) return;
    openMsgMenu(e, message);
  };

  const copyMessageText = async (message) => {
    try {
      await navigator.clipboard.writeText(stripTextStyles(message.body || ''));
      showToast('Текст скопирован');
    } catch {
      showToast('Не удалось скопировать текст');
    }
  };

  const pinMessageAction = async (message) => {
    try {
      await api.pinMessage(selectedChatId, message.id);
      await refreshChatDetail(selectedChatId);
      showToast('Сообщение закреплено');
    } catch (err) {
      showToast(errorText(err));
    }
  };

  const unpinMessageAction = async () => {
    try {
      await api.unpinMessage(selectedChatId);
      await refreshChatDetail(selectedChatId);
      showToast('Сообщение откреплено');
    } catch (err) {
      showToast(errorText(err));
    }
  };

  const forwardMessageAction = async (targetChatId) => {
    if (!forwardMsg || forwardBusy) return;
    setForwardBusy(true);
    try {
      await api.forwardMessage(targetChatId, forwardMsg.id);
      setForwardMsg(null);
      showToast('Сообщение переслано');
      loadChats().catch(() => {});
    } catch (err) {
      showToast(errorText(err));
    } finally {
      setForwardBusy(false);
    }
  };

  const deleteMessage = async (message) => {
    if (!window.confirm('Удалить сообщение? Оно останется как «Сообщение удалено».')) return;
    try {
      const updated = await api.del(`/api/chats/${selectedChatId}/messages/${message.id}`);
      applyMessages((prev) => prev.map((m) => (m.id === updated.id ? updated : m)));
      loadChats().catch(() => {});
    } catch (err) {
      showToast(errorText(err));
    }
  };

  // --- Участники (только GROUP, только OWNER — проверяет бэк) ---

  const addParticipantById = async (userId) => {
    if (!selectedChatId || addParticipantBusy) return;
    setAddParticipantBusy(true);
    try {
      const updated = await api.post(`/api/chats/${selectedChatId}/participants`, { userId });
      setChatDetail(updated);
      setChats((prev) => prev.map((c) => (c.id === updated.id ? updated : c)));
      setAddParticipantQuery('');
      setAddParticipantResults([]);
      seedFromParticipants(updated.participants || []);
      showToast('Приглашение отправлено');
    } catch (err) {
      showToast(errorText(err));
    } finally {
      setAddParticipantBusy(false);
    }
  };

  const removeParticipant = async (participant) => {
    const target = usersById[participant.userId];
    if (!window.confirm(`Убрать ${userLabel(target, participant.userId)} из беседы?`)) return;
    try {
      await api.del(`/api/chats/${selectedChatId}/participants/${participant.userId}`);
      const updated = await api.get(`/api/chats/${selectedChatId}`);
      seedFromParticipants(updated.participants || []);
      setChatDetail(updated);
      setChats((prev) => prev.map((c) => (c.id === updated.id ? updated : c)));
      showToast('Участник убран');
    } catch (err) {
      showToast(errorText(err));
    }
  };

  // --- Профиль / выход ---

  /** Применить полный профиль своего пользователя (ответы /me, PATCH, аватарки). */
  const applyUserProfile = useCallback((profile) => {
    if (!profile?.id) return;
    if (userRef.current?.id === profile.id) api.storeProfile(profile);
    setUser((prev) => (prev && prev.id === profile.id ? { ...prev, ...profile } : prev));
    setUsersById((prev) => ({ ...prev, [profile.id]: { ...(prev[profile.id] || {}), ...profile } }));
  }, []);

  const handleAuthed = async (auth) => {
    if (joinToken) setJoinAuto(true);
    setAccessToken(auth.accessToken);
    setUser((prev) =>
      prev && prev.id === auth.id
        ? { ...prev, username: auth.username || prev.username, displayName: auth.displayName || prev.displayName }
        : { id: auth.id, username: auth.username, displayName: auth.displayName },
    );
    try {
      const me = await api.get('/api/users/me');
      applyUserProfile(me);
    } catch {
      // Минимальный профиль из AuthResponse уже установлен; полный подтянется позже.
    }
  };

  const logout = () => {
    // Эндпоинта logout в бэке нет: чистим локальную сессию.
    // httpOnly refresh-cookie отозвать с клиента нельзя — новый вход её перезапишет.
    api.clearSession();
    setUser(null);
    setAccessToken(null);
    setChats([]);
    setProfileOpen(false);
    closeChat();
    applyMessages([]);
  };

  const saveProfile = async (e) => {
    e.preventDefault();
    setProfileSaving(true);
    try {
      if (!profileName.trim()) throw new Error('Отображаемое имя не может быть пустым');
      // statusText: строка "" очищает статус на бэке, >255 после trim и
      // HTML/управляющие символы он отклоняет 400 — повторяем проверку на клиенте.
      const status = profileStatus.trim();
      if (status.length > 255) throw new Error('Статус длиннее 255 символов');
      // eslint-disable-next-line no-control-regex
      if (/[<>\u0000-\u001f\u007f]/.test(status)) {
        throw new Error('Статус — обычный текст без HTML и управляющих символов');
      }
      const updated = await api.patch('/api/users/me', {
        displayName: profileName.trim(),
        statusText: profileStatus,
      });
      applyUserProfile(updated);
      showToast('Профиль обновлён');
    } catch (err) {
      showToast(errorText(err));
    } finally {
      setProfileSaving(false);
    }
  };

  const onAvatarFile = async (e) => {
    const file = e.target.files?.[0];
    e.target.value = '';
    if (!file) return;
    setAvatarError(null);
    const allowed = ['image/jpeg', 'image/png', 'image/webp'];
    if (!allowed.includes((file.type || '').toLowerCase())) {
      setAvatarError('Аватарка должна быть JPEG, PNG или WebP');
      return;
    }
    if (file.size > MAX_ATTACHMENT_BYTES) {
      setAvatarError('Аватарка больше 10 МБ');
      return;
    }
    setAvatarBusy(true);
    try {
      const updated = await api.uploadAvatar(file);
      applyUserProfile(updated);
      setAvatarBump((b) => b + 1);
      showToast('Аватарка обновлена');
    } catch (err) {
      setAvatarError(errorText(err));
    } finally {
      setAvatarBusy(false);
    }
  };

  const deleteAvatar = async () => {
    if (!window.confirm('Удалить аватарку?')) return;
    setAvatarBusy(true);
    setAvatarError(null);
    try {
      const updated = await api.deleteAvatar();
      applyUserProfile(updated);
      setAvatarBump((b) => b + 1);
      showToast('Аватарка удалена');
    } catch (err) {
      setAvatarError(errorText(err));
    } finally {
      setAvatarBusy(false);
    }
  };

  const handleChatCreated = (chat) => {
    rememberChatId(chat.id);
    setNewChatOpen(false);
    setChats((prev) => [chat, ...prev.filter((c) => c.id !== chat.id)]);
    seedFromParticipants(chat.participants || []);
    openChat(chat.id);
    loadChats().catch(() => {});
  };

  if (bootLoading) {
    return (
      <div className="boot-screen">
        <div className="brand-mark">S</div>
        <p>Подключаемся к Spiritus…</p>
      </div>
    );
  }

  if (!user) {
    return <AuthScreen onAuthed={handleAuthed} joinHint={!!joinToken} />;
  }

  if (joinToken) {
    return (
      <JoinScreen
        token={joinToken}
        autoJoin={joinAuto}
        onClose={finishJoin}
        onJoined={(chat) => {
          finishJoin();
          if (chat?.participants) handleChatCreated(chat);
          else { loadChats().catch(() => {}); openChat(chat.id); }
        }}
      />
    );
  }

  const selectedChat = chats.find((c) => c.id === selectedChatId) || chatDetail;
  const myParticipant = (chatDetail?.participants || []).find((p) => p.userId === meId);
  const isGroupOwner = chatDetail?.type === 'GROUP' && myParticipant?.role === 'OWNER';
  // #538: право закрепления (как requireCanModerate на бэке): GROUP/CHANNEL — OWNER/ADMIN, остальные — любой участник.
  const canModerateChat = chatDetail
    ? chatDetail.type === 'GROUP' || chatDetail.type === 'CHANNEL'
      ? myParticipant?.role === 'OWNER' || myParticipant?.role === 'ADMIN'
      : true
    : false;
  const pinnedMessageId = chatDetail?.pinnedMessage?.id || null;
  // #540: вкладки папок — сначала фильтр по папке, потом поиск (порядок сервера сохраняется:
  // закреплённые сверху, как в Android).
  const folderChats = filterChatsByFolder(chats, selectedFolder);
  const filteredChats = folderChats.filter((chat) => {
    if (!chatQuery.trim()) return true;
    const q = chatQuery.trim().toLowerCase();
    const haystack = [
      chatTitle(chat, meId, usersById),
      chat.lastMessage?.body || '',
      ...(chat.participants || []).flatMap((p) => [p.displayName || '', p.username || '', p.statusText || '']),
    ]
      .join(' ')
      .toLowerCase();
    return haystack.includes(q);
  });

  const currentChat = applyOverridesToChat(chatDetail, contactOv, meId) || selectedChat;
  // #633: аватарка GROUP/CHANNEL — из chat.avatarUrl; профиль собеседника — только у личных чатов.
  const currentAvatarProfile = chatAvatarProfile(currentChat, meId, usersById);
  const currentOtherProfile =
    currentChat?.type === 'DIRECT' || currentChat?.type === 'SECRET'
      ? otherProfile(currentChat, meId, usersById)
      : null;
  // #539: «печатает…» в шапке открытого чата (в группах — с именами авторов из профилей).
  const headerTyping = (() => {
    const ids = Object.keys(typingMap[selectedChatId] || {}).filter((id) => id !== meId);
    if (!ids.length) return null;
    const isPrivate = !(currentChat?.type === 'GROUP' || currentChat?.type === 'CHANNEL');
    return typingLabel(typingNamesOf(currentChat, ids, usersById), isPrivate);
  })();

  const openProfile = () => {
    setProfileName(user.displayName || '');
    setProfileStatus(user.statusText || '');
    setAvatarError(null);
    setProfileOpen(true);
  };

  /** #633: поп-ап профиля другого пользователя (не информация о чате). */
  const openContactProfile = (profile) => {
    if (!profile?.id || profile.id === meId) return;
    setOvError(null);
    setContactProfile(profile);
  };

  /** #548: выполнить действие над своим override'ом контакта и обновить карту и карточку профиля. */
  const runOverrideAction = async (action) => {
    setOvError(null);
    setOvBusy(true);
    try {
      const res = await action();
      const list = await api.contactOverrides();
      const map = overridesMap(list);
      setContactOv(map);
      if (res?.id) {
        setContactProfile((prev) => (prev && prev.id === res.id
          ? applyOverride(
            { ...prev, displayName: res.displayName ?? prev.displayName, avatarUrl: res.avatarUrl ?? null, updatedAt: res.updatedAt || prev.updatedAt },
            map[res.id],
          )
          : prev));
      }
    } catch (err) {
      setOvError(errorText(err));
    } finally {
      setOvBusy(false);
    }
  };

  const renameContactForMe = () => {
    if (!contactProfile) return;
    const current = contactOv[contactProfile.id]?.displayName || contactProfile.displayName || '';
    const value = window.prompt('Имя для меня (пусто — вернуть настоящее)', current);
    if (value === null) return;
    runOverrideAction(() => api.setContactName(contactProfile.id, value.trim()));
  };

  const onContactAvatarFile = (e) => {
    const file = e.target.files?.[0];
    e.target.value = '';
    if (!file || !contactProfile) return;
    if (!['image/jpeg', 'image/png', 'image/webp'].includes((file.type || '').toLowerCase())) {
      setOvError('Фото должно быть JPEG, PNG или WebP');
      return;
    }
    runOverrideAction(() => api.setContactAvatar(contactProfile.id, file));
  };

  /** Из поп-апа профиля — открыть существующий личный чат или создать новый по @nickname-профилю. */
  const startDirectWith = async (profile) => {
    if (!profile?.id || profile.id === meId) return;
    setContactProfile(null);
    const existing = chats.find(
      (c) => c.type === 'DIRECT' && (c.participants || []).some((p) => p.userId === profile.id),
    );
    if (existing) {
      openChat(existing.id);
      return;
    }
    try {
      handleChatCreated(await api.post('/api/chats', { type: 'DIRECT', participantIds: [profile.id] }));
    } catch (err) {
      showToast(errorText(err));
    }
  };

  return (
    <div className={`app-layout ${selectedChatId ? 'chat-open' : ''}`}>
      {/* Сайдбар со списком чатов */}
      <aside className="sidebar">
        <header className="sidebar-header">
          <div className="sidebar-brand">
            <h1>Чаты</h1>
            <span
              className={`presence-indicator ${sseConnected ? '' : 'offline'}`}
              title={sseConnected ? 'Подключено' : 'Офлайн-обновления'}
            />
          </div>
          <div className="sidebar-actions">
            <button type="button" className="icon-button" title="Сменить тему" aria-label="Сменить тему" onClick={() => setThemeMode(isDarkTheme ? 'light' : 'dark')}>
              <Icon name={isDarkTheme ? 'sun' : 'moon'} size={23} />
            </button>
            <button type="button" className="icon-button" title="Поиск" aria-label="Поиск" onClick={() => chatSearchRef.current?.focus()}>
              <Icon name="search" size={23} />
            </button>
            <button type="button" className="icon-button avatar-button" title="Мой профиль" aria-label="Мой профиль" onClick={openProfile}>
              <Avatar profile={user} sizeClass="small-avatar" showPresence versionBump={avatarBump} />
            </button>
          </div>
        </header>

        <div className="chat-search">
          <input
            ref={chatSearchRef}
            value={chatQuery}
            onChange={(e) => setChatQuery(e.target.value)}
            placeholder="Поиск по чатам…"
          />
        </div>

        {/* #540: вкладки папок — «Все» + папки + «Без папки» (порядок вкладок как на Android). */}
        <div className="folder-tabs" role="tablist" aria-label="Папки чатов">
          <button
            type="button"
            role="tab"
            aria-selected={selectedFolder == null}
            className={`folder-tab ${selectedFolder == null ? 'active' : ''}`}
            onClick={() => setSelectedFolder(null)}
          >
            Все
          </button>
          {folders.map((folder) => (
            <button
              type="button"
              role="tab"
              key={folder.id}
              aria-selected={selectedFolder === folder.id}
              className={`folder-tab ${selectedFolder === folder.id ? 'active' : ''}`}
              title={folder.title}
              onClick={() => setSelectedFolder(folder.id)}
            >
              {folder.title}
            </button>
          ))}
          {folders.length > 0 && (
            <button
              type="button"
              role="tab"
              aria-selected={selectedFolder === NO_FOLDER}
              className={`folder-tab ${selectedFolder === NO_FOLDER ? 'active' : ''}`}
              onClick={() => setSelectedFolder(NO_FOLDER)}
            >
              Без папки
            </button>
          )}
          <button
            type="button"
            className="folder-tab folder-tab-manage"
            title={folders.length >= FOLDER_LIMIT ? `Максимум ${FOLDER_LIMIT} папок` : 'Создать и настроить папки'}
            aria-label="Управление папками"
            onClick={() => setFolderManageOpen(true)}
          >
            +
          </button>
        </div>

        <div className="chat-list">
          {chatsLoading && !chats.length && <p className="muted pad">Загружаем чаты…</p>}
          {chatsError && (
            <div className="pad">
              <div className="alert alert-error">{chatsError}</div>
              <button type="button" className="secondary-button" onClick={() => loadChats()}>Повторить</button>
            </div>
          )}
          {!chatsLoading && !chats.length && !chatsError && (
            <div className="empty-state">
              <p>У вас пока нет чатов</p>
              <button type="button" className="primary-button" onClick={() => setNewChatOpen(true)}>Создать первый чат</button>
            </div>
          )}
          {/* #540: пустая выбранная папка (поиск не в счёт — при поиске список и так фильтруется). */}
          {!chatsLoading && !chatsError && chats.length > 0 && !folderChats.length && !chatQuery.trim() && (
            <div className="empty-state">
              <p>{selectedFolder === NO_FOLDER ? 'Нет чатов вне папок' : 'В этой папке пока нет чатов'}</p>
              <p className="muted">Перенести чат сюда: меню чата (⋮) → «Перенести в папку».</p>
            </div>
          )}
          {filteredChats.map((chat) => {
            const title = chatTitle(chat, meId, usersById);
            // #539: «печатает…» заменяет превью последнего сообщения (как в Android-списке).
            const typingIds = Object.keys(typingMap[chat.id] || {}).filter((id) => id !== meId);
            const chatTyping = typingIds.length
              ? typingLabel(
                  typingNamesOf(chat, typingIds, usersById),
                  !(chat.type === 'GROUP' || chat.type === 'CHANNEL'),
                )
              : null;
            // #540: бейдж по образцу Android — упоминания в группах/каналах важнее непрочитанных,
            // у заглушённого чата бейдж приглушённый; иконка закрепления — только когда бейджа нет.
            const mentions = chat.mentionUnreadCount || 0;
            const unread = chat.unreadCount || 0;
            const badgeText =
              mentions > 0 && (chat.type === 'GROUP' || chat.type === 'CHANNEL')
                ? `@${mentions}`
                : unread > 0
                  ? unread > 99
                    ? '99+'
                    : String(unread)
                  : null;
            const isMuted = Boolean(chat.mutedUntil);
            const isPinned = Boolean(chat.pinnedAt);
            // #632: галочки у последнего своего сообщения (как в Android — кроме SELF/CHANNEL).
            const lastTicks = chatListTicks(chat.lastMessage, meId, chat.type, chat.participants);
            return (
              <div
                key={chat.id}
                role="button"
                tabIndex={0}
                className={`chat-item ${isSavedChat(chat) ? 'saved' : ''} ${chat.id === selectedChatId ? 'active' : ''}`}
                onClick={() => openChat(chat.id)}
                onKeyDown={(e) => {
                  if (e.key === 'Enter' || e.key === ' ') {
                    e.preventDefault();
                    openChat(chat.id);
                  }
                }}
                onContextMenu={(e) => openChatMenu(e, chat)}
              >
                {/* #649: значок закреплённого чата переехал в верхнюю строку — слева от времени. */}
                <Avatar
                  profile={chatAvatarProfile(chat, meId, usersById)}
                  name={title}
                  icon={isSavedChat(chat) ? 'bookmark' : null}
                  showPresence={chat.type === 'DIRECT' || chat.type === 'SECRET'}
                />
                <span className="chat-item-text">
                  <span className="chat-item-top">
                    <strong>{title}{botBadge(chat.type === 'DIRECT' ? otherProfile(chat, meId, usersById) : null)}</strong>
                    {/* #649: значок закреплённого чата — слева от времени, как в Telegram. */}
                    <span className="chat-item-top-meta">
                      {isPinned && <span className="chat-pin-dot" title="Закреплён чат" aria-label="Закреплён чат" />}
                      <small>{formatListTime(chat.lastMessage?.createdAt || chat.updatedAt)}</small>
                    </span>
                  </span>
                  <span className={`chat-item-preview ${chatTyping ? 'typing-indicator' : ''}`}>
                    {chatTyping
                      ? chatTyping
                      : chat.lastMessage?.senderId && chat.type === 'GROUP' && chat.lastMessage.senderId !== meId
                        ? `${userLabel(usersById[chat.lastMessage.senderId], chat.lastMessage.senderId)}: ${lastMessagePreview(chat)}`
                        : lastMessagePreview(chat)}
                  </span>
                </span>
                {/* #632: на место иконки закрепления справа встают галочки последнего сообщения. */}
                {lastTicks && <ReadTicks state={lastTicks} className="chat-item-ticks" />}
                {badgeText && (
                  <span className={`unread-badge ${isMuted ? 'muted' : ''}`}>{badgeText}</span>
                )}
                <button
                  type="button"
                  className="chat-item-more"
                  aria-label={`Меню чата «${title}»`}
                  onClick={(e) => openChatMenu(e, chat)}
                  onKeyDown={(e) => e.stopPropagation()}
                >
                  <Icon name="more" />
                </button>
              </div>
            );
          })}

          {nextCursor && !chatQuery && (
            <button type="button" className="link-button pad-button" onClick={() => loadChats({ append: true })} disabled={chatsLoadingMore}>
              {chatsLoadingMore ? 'Загружаем…' : 'Показать ещё чаты'}
            </button>
          )}
        </div>

        <button type="button" className="fab" onClick={() => setNewChatOpen(true)} aria-label="Новый чат" title="Новый чат">+</button>
      </aside>

      {/* Окно чата */}
      <main className="chat-main">
        {!selectedChatId ? (
          <div className="chat-placeholder">
            <div className="brand-mark large">S</div>
            <h2>Выберите чат слева</h2>
            <p>Или создайте новый — личный поиском по @nickname или беседу с несколькими участниками.</p>
            <button type="button" className="primary-button" onClick={() => setNewChatOpen(true)}>Новый чат</button>
          </div>
        ) : (
          <>
            <header className="chat-header">
              <button type="button" className="icon-button back-button" onClick={closeChat} aria-label="К списку чатов"><Icon name="back" /></button>
              {/* #633: аватар и имя собеседника открывают профиль пользователя;
                  информация о чате — отдельной кнопкой (и по клику в беседе/канале). */}
              <button
                type="button"
                className="chat-title-block"
                onClick={() => (currentOtherProfile ? openContactProfile(currentOtherProfile) : setShowInfo(true))}
              >
                <Avatar
                  profile={currentAvatarProfile}
                  name={chatTitle(currentChat, meId, usersById)}
                  icon={isSavedChat(currentChat) ? 'bookmark' : null}
                  showPresence={Boolean(currentOtherProfile)}
                />
                <span>
                  <strong>{chatTitle(currentChat, meId, usersById)}{botBadge(currentOtherProfile)}</strong>
                  <small className={headerTyping ? 'typing-indicator' : ''} title={currentOtherProfile?.statusText || ''}>
                    {headerTyping
                      ? headerTyping
                      : currentChat?.type === 'GROUP'
                        ? `Беседа · участников: ${(currentChat.participants || []).length}`
                        : [
                            presenceText(currentOtherProfile) || 'Личный чат 1-на-1',
                            currentOtherProfile?.statusText ? `«${currentOtherProfile.statusText}»` : '',
                          ]
                            .filter(Boolean)
                            .join(' · ')}
                  </small>
                </span>
              </button>
              <button
                type="button"
                className="icon-button chat-info-button"
                title="Информация о чате"
                aria-label="Информация о чате"
                aria-expanded={Boolean(showInfo)}
                onClick={() => setShowInfo((v) => !v)}
              >
                <Icon name="info" />
              </button>
            </header>

            {showInfo && chatDetail && (
              <section className="chat-info">
                <h3>{chatDetail.type === 'GROUP' ? 'Участники беседы' : 'Участники'}</h3>
                <ul className="participant-list">
                  {(chatDetail.participants || []).map((p) => {
                    const participantUser = { ...(usersById[p.userId] || {}), ...participantProfile(p) };
                    const status = p.statusText || participantUser.statusText;
                    return (
                      <li key={p.userId}>
                        <Avatar profile={participantUser} sizeClass="small-avatar" showPresence />
                        <span className="participant-text">
                          <strong>
                            {p.userId === meId ? (
                              `${userLabel(participantUser, p.userId)} (вы)`
                            ) : (
                              <button
                                type="button"
                                className="link-button participant-name"
                                onClick={() => openContactProfile(participantUser)}
                              >
                                {userLabel(participantUser, p.userId)}
                              </button>
                            )}
                            {botBadge(participantUser)}
                          </strong>
                          <small>
                            {participantUser.username ? `@${participantUser.username} · ` : ''}
                            {presenceText(participantUser)}
                          </small>
                          <small>в чате с {formatListTime(p.joinedAt)}</small>
                          {status && <small className="status-line">«{status}»</small>}
                        </span>
                        {participantLabel(p.restrictions) && <small className="status-line">{participantLabel(p.restrictions)}</small>}
                        <span className={`role-badge ${p.role === 'OWNER' ? 'owner' : ''}`}>{p.role}</span>
                        {isGroupOwner && p.userId !== meId && (
                          <button type="button" className="link-button danger" onClick={() => removeParticipant(p)}>
                            Убрать
                          </button>
                        )}
                      </li>
                    );
                  })}
                </ul>
                {isGroupOwner && (
                  <div className="add-participant">
                    <div className="field-caption">Добавить участника по @nickname</div>
                    <input
                      aria-label="Поиск нового участника по @nickname"
                      value={addParticipantQuery}
                      onChange={(e) => setAddParticipantQuery(e.target.value)}
                      placeholder="@username нового участника…"
                      autoComplete="off"
                    />
                    {addParticipantSearching && <p className="muted small-text">Ищем…</p>}
                    {addParticipantSearchError && (
                      <div className="alert alert-error">{addParticipantSearchError}</div>
                    )}
                    <UserSearchList
                      users={addParticipantResults.filter(
                        (u) => !(chatDetail.participants || []).some((p) => p.userId === u.id),
                      )}
                      onPick={(u) => addParticipantById(u.id)}
                    />
                  </div>
                )}
                {chatDetail.type === 'GROUP' && !isGroupOwner && (
                  <p className="muted small-text">Состав беседы меняет только OWNER.</p>
                )}
                {chatDetail.type === 'GROUP' && (myParticipant?.role === 'OWNER' || myParticipant?.role === 'ADMIN') && (
                  <label className="forum-toggle">
                    <input type="checkbox" checked={Boolean(chatDetail.forum)} onChange={toggleForum} />
                    {' '}Режим тем (форум)
                  </label>
                )}
              </section>
            )}

            {chatDetail?.forum && !activeTopic && (
              <ForumTopics
                topics={topics}
                loading={topicsLoading}
                error={topicsError}
                role={myParticipant?.role}
                meId={meId}
                onOpen={openTopic}
                onCreate={createTopic}
                onRename={renameTopic}
                onToggleClosed={toggleTopicClosed}
                onDelete={deleteTopic}
              />
            )}
            {chatDetail?.forum && activeTopic && (
              <div className="pinned-bar">
                <button type="button" className="link-button" onClick={backToTopics}><Icon name="back" size={16} /> Темы</button>
                <strong>
                  {activeTopic.iconEmoji ? `${activeTopic.iconEmoji} ` : ''}
                  {activeTopic.general ? 'General' : activeTopic.title}
                  {activeTopic.closed && <Icon name="lock" size={13} />}
                </strong>
              </div>
            )}
            <section className="messages-scroll" ref={messagesScrollRef} hidden={Boolean(chatDetail?.forum && !activeTopic)} style={chatBgStyle}>
              {/* #538: закреплённое сообщение — полоса вверху чата, клик прокручивает к сообщению */}
              {chatDetail?.pinnedMessage && !chatDetail.pinnedMessage.deleted && (
                <button
                  type="button"
                  className="pinned-bar"
                  onClick={() => jumpToMessage(chatDetail.pinnedMessage.id)}
                  title="Перейти к закреплённому сообщению"
                >
                  <span className="pinned-bar-icon"><Icon name="pin" size={16} /></span>
                  <span className="pinned-bar-text">
                    <strong>Закреплённое сообщение</strong>
                    <small>
                      {chatDetail.pinnedMessage.senderId && chatDetail.type === 'GROUP'
                        ? `${chatDetail.pinnedMessage.senderId === meId ? 'Вы' : userLabel(usersById[chatDetail.pinnedMessage.senderId], chatDetail.pinnedMessage.senderId)}: `
                        : ''}
                      {messagePreviewText(chatDetail.pinnedMessage)}
                    </small>
                  </span>
                </button>
              )}
              {messagesLoading && <p className="muted center">Загружаем сообщения…</p>}
              {messagesError && (
                <div className="center-block">
                  <div className="alert alert-error">{messagesError}</div>
                  <button type="button" className="secondary-button" onClick={() => openChat(selectedChatId)}>Повторить</button>
                </div>
              )}

              {!!messages.length && (
                <button type="button" className="link-button center-link" onClick={loadOlder} disabled={loadingOlder || !hasMoreOlder}>
                  {loadingOlder ? 'Загружаем…' : hasMoreOlder ? 'Показать более ранние сообщения' : ''}
                </button>
              )}

              {hashtagFilter && (
                <div className="hashtag-filter">
                  <span>Сообщения с {hashtagFilter}</span>
                  <button type="button" className="link-button" onClick={() => setHashtagFilter(null)} aria-label="Сбросить фильтр"><Icon name="close" size={16} /></button>
                </div>
              )}

              {(hashtagFilter
                ? messages.filter((m) => !m.deleted && !m.nonce && m.body &&
                    stripTextStyles(m.body).toLowerCase().split(/[^\p{L}\p{N}_#]+/u).includes(hashtagFilter.toLowerCase()))
                : messages
              ).map((message, index, shown) => {
                const own = message.senderId === meId;
                // #632: галочки только у своего не удалённого сообщения (SELF/CHANNEL — без них).
                const ticks = own ? bubbleTicks(message, meId, chatDetail?.type) : null;
                const prev = shown[index - 1];
                const showDay = !prev || dayKey(prev.createdAt) !== dayKey(message.createdAt);
                const sender = usersById[message.senderId];
                const forwarded = !message.deleted ? forwardedLabel(message, usersById) : null;
                const channelPost = chatDetail?.type === 'CHANNEL' && !message.parentMessageId;
                const bare = isBareSticker(message, { channelPost });
                return (
                  <div key={message.id} data-message-id={message.id}>
                    {showDay && <div className="day-separator"><span>{formatDayLabel(message.createdAt)}</span></div>}
                    <div
                      className={`message-row ${own ? 'own' : ''}`}
                      onClick={(e) => openMsgMenuTap(e, message)}
                    >
                      {!own && <Avatar profile={sender} sizeClass="small-avatar" />}
                      {bare ? (
                        /* #631: «голый» стикер — без пузыря, имени файла, размера и кнопки скачивания */
                        <div className="message-bubble bare-sticker">
                          <StickerImage message={message} attachment={message.attachments?.find(isStickerAttachment)} />
                          <span className="bare-meta">
                            {formatTime(message.createdAt)}
                            {ticks && <ReadTicks state={ticks} />}
                          </span>
                        </div>
                      ) : (
                        <div className={`message-bubble ${message.deleted ? 'deleted' : ''} ${own ? 'own' : ''}`}>
                          {!own && chatDetail?.type === 'GROUP' && (
                            <div className="message-sender">{userLabel(sender, message.senderId)}{botBadge(sender)}</div>
                          )}
                          {message.viaBot && <div className="via-bot">via @{message.viaBot.username}</div>}

                          {/* #538: «Переслано от …» — indication исходного автора */}
                          {forwarded && (
                            <div className="forwarded-label" title="Сообщение переслано"><Icon name="forward" size={14} /> {forwarded}</div>
                          )}

                          {/* #538: цитата ответа — клик прокручивает к оригиналу */}
                          {!message.deleted && message.replyTo && (
                            <button
                              type="button"
                              className="reply-quote"
                              onClick={() => jumpToMessage(message.replyTo.id)}
                              title="Показать оригинал"
                            >
                              <strong>
                                {message.replyTo.senderId === meId
                                  ? 'Вы'
                                  : message.replyTo.senderDisplayName || userLabel(usersById[message.replyTo.senderId], message.replyTo.senderId)}
                              </strong>
                              <small>{messagePreviewText(message.replyTo)}</small>
                            </button>
                          )}

                          {message.deleted ? (
                            <span className="deleted-text">Сообщение удалено</span>
                          ) : (
                            <>
                              {message.quoteText && !message.poll && (
                                <blockquote className="md-quote msg-quote-fragment">{message.quoteText}</blockquote>
                              )}
                              {message.poll ? (
                                <Poll chatId={selectedChatId} message={message} onError={showToast}
                                      onUpdated={(updated) => applyMessages((prev) => prev.map((m) => (m.id === updated.id ? updated : m)))} />
                              ) : message.invite ? (
                                <InviteCard message={message} meId={meId} onError={showToast}
                                            onRefresh={() => api.getMessage(message.chatId, message.id)
                                              .then((updated) => applyMessages((prev) => prev.map((m) => (m.id === updated.id ? updated : m))))
                                              .catch(() => {})}
                                            onAccepted={(chatId) => { loadChats().catch(() => {}); openChat(chatId); }} />
                              ) : message.body && (
                                <MessageBody body={message.body} raw={!!message.nonce} onHashtag={(tag) => setHashtagFilter(tag)} onBotLink={botsEnabled ? openBotLink : undefined} />
                              )}
                              {botsEnabled && message.replyMarkup && (
                                <InlineButtons
                                  markup={message.replyMarkup}
                                  busyKey={botBusy?.messageId === message.id ? botBusy.key : null}
                                  onPress={(action, key) => pressInlineButton(message, action, key)}
                                />
                              )}
                              {!!message.attachments?.length && (() => {
                                // #163/#631: до 4 фото плиткой, остальные — из лайтбокса по «+N»;
                                // стикер — «голым» изображением, не чипом; прочие файлы — списком.
                                const stickerAtt = message.attachments.find(isStickerAttachment);
                                const grid = imageGridItems(message.attachments);
                                const inGrid = new Set([...grid.shown, ...grid.extra].map((a) => a.id));
                                const rest = message.attachments.filter((a) => !isStickerAttachment(a) && !inGrid.has(a.id));
                                const allPhotos = [...grid.shown, ...grid.extra];
                                const openGrid = (start) => openLightbox(
                                  allPhotos.map((p) => ({ id: p.id, fileName: p.fileName })),
                                  start,
                                );
                                return (
                                  <span className="message-attachments">
                                    {stickerAtt && <StickerImage message={message} attachment={stickerAtt} />}
                                    {!!grid.shown.length && (
                                      <span className={`image-grid ${grid.hidden ? 'n4' : `n${Math.min(grid.shown.length, 4)}`}`}>
                                        {grid.shown.map((a, i) => (
                                          <span className="image-grid-cell" key={a.id}>
                                            <AttachmentChip
                                              attachment={a}
                                              compact
                                              onError={showToast}
                                              onOpenImage={() => openGrid(
                                                grid.hidden && i === grid.shown.length - 1 ? grid.shown.length : i,
                                              )}
                                            />
                                            {grid.hidden && i === grid.shown.length - 1 && (
                                              <button
                                                type="button"
                                                className="image-grid-more"
                                                onClick={() => openGrid(grid.shown.length)}
                                                aria-label={`Показать ещё ${grid.hidden} изображений`}
                                              >
                                                +{grid.hidden}
                                              </button>
                                            )}
                                          </span>
                                        ))}
                                      </span>
                                    )}
                                    {rest.map((a) => (
                                      <AttachmentChip
                                        key={a.id}
                                        attachment={a}
                                        onError={showToast}
                                        onOpenImage={(item) => openLightbox([item])}
                                      />
                                    ))}
                                  </span>
                                );
                              })()}
                              {/* #631: карточка превью ссылки (появляется в т.ч. по SSE message.updated) */}
                              {isOpenableWebUrl(message.linkPreview?.url) && (
                                <LinkPreviewCard
                                  chatId={message.chatId}
                                  messageId={message.id}
                                  preview={message.linkPreview}
                                />
                              )}
                            </>
                          )}

                          <span className="message-meta">
                            {message.editedAt && !message.deleted ? 'изменено · ' : ''}
                            {formatTime(message.createdAt)}
                            {ticks && <ReadTicks state={ticks} />}
                            {/* #658: «Изменить/Удалить» переехали в контекстное меню сообщения. */}
                          </span>
                        </div>
                      )}
                    </div>
                  </div>
                );
              })}
              {showStartCard && (
                <BotStartCard
                  name={chatTitle(currentChat, meId, usersById)}
                  description={(chatDetail?.participants || currentChat?.participants || []).find((p) => (p.isBot || p.kind === 'BOT') && p.userId !== meId)?.botDescription || null}
                  busy={sending}
                  onStart={() => { sendBotText(startText(startPayload?.chatId === selectedChatId ? startPayload.payload : '')); setStartPayload(null); }}
                />
              )}
              {!messagesLoading && !messages.length && !messagesError && !showStartCard && (
                <p className="muted center">Сообщений пока нет. Напишите первое.</p>
              )}
            </section>

            {reasonFor(myParticipant?.restrictions, 'messages') && (
              <div className="composer muted center" role="status">{reasonFor(myParticipant?.restrictions, 'messages')}</div>
            )}
            <form
              className="composer"
              hidden={Boolean(reasonFor(myParticipant?.restrictions, 'messages')) || Boolean(chatDetail?.forum && !activeTopic)}
              onSubmit={(e) => { e.preventDefault(); sendMessage(); }}
            >
              {!!pendingFiles.length && (
                <div className="pending-files">
                  {pendingFiles.map((pending) => (
                    <span className="pending-file" key={pending.key}>
                      <span title={pending.file.name}>
                        {pending.file.name}
                        {(pending.status === 'uploading' || pending.attachmentId) && (
                          <small>
                            {pending.status === 'uploading' ? ' · загружаем…' : ' · прикреплён к отправке'}
                          </small>
                        )}
                      </span>
                      <button type="button" className="icon-button" onClick={() => removePending(pending.key)} aria-label="Убрать файл"><Icon name="close" size={16} /></button>
                    </span>
                  ))}
                </div>
              )}

              {composerError && <div className="alert alert-error">{composerError}</div>}

              {/* #658: редактирование — плашка над полем ввода (стиль как у reply-bar); текст в основном поле. */}
              {editingId && (
                <div className="reply-bar edit-bar">
                  <span className="reply-bar-arrow"><Icon name="edit" size={16} /></span>
                  <button type="button" className="reply-bar-text" onClick={() => jumpToMessage(editingId)} title="Показать сообщение">
                    <strong>Редактирование</strong>
                    <small>{messagePreviewText(messages.find((m) => m.id === editingId) || { body: draft })}</small>
                  </button>
                  <button type="button" className="icon-button" onClick={cancelEdit} aria-label="Отменить редактирование">
                    <Icon name="close" />
                  </button>
                </div>
              )}

              {/* #538: ответ на сообщение — плашка над полем ввода */}
              {replyTo && (
                <div className="reply-bar">
                  <span className="reply-bar-arrow"><Icon name="reply" size={16} /></span>
                  <button type="button" className="reply-bar-text" onClick={() => jumpToMessage(replyTo.id)} title="Показать оригинал">
                    <strong>
                      {replyTo.senderId === meId ? 'Вы' : userLabel(usersById[replyTo.senderId], replyTo.senderId)}
                    </strong>
                    <small>{messagePreviewText(replyTo)}</small>
                  </button>
                  <button type="button" className="icon-button" onClick={() => setReplyTo(null)} aria-label="Отменить ответ">
                    <Icon name="close" />
                  </button>
                </div>
              )}

              {emojiOpen && (
                <EmojiPanel
                  data={emojiData}
                  recents={emojiRecents}
                  prefs={emojiPrefs}
                  onPref={setEmojiPref}
                  onInsert={insertAtCursor}
                  onSendSticker={sendSticker}
                  onClose={() => setEmojiOpen(false)}
                  selfId={meId}
                  disabled={sending}
                />
              )}
              {!emojiOpen && (
                <StickerSuggest
                  draft={draft}
                  prefs={emojiPrefs}
                  recents={stickerRecents}
                  favorites={stickerFavorites}
                  disabled={sending}
                  onPick={(packId, sticker) => { setDraft(''); sendSticker(packId, sticker); }}
                />
              )}
              {!!emojiSuggestions?.items.length && (
                <div className="emoji-suggest" role="listbox" aria-label="Подсказки эмодзи">
                  {emojiSuggestions.items.map((s) => (s.type === 'standard'
                    ? <button type="button" key={s.emoji} className="emoji-cell" onClick={() => pickSuggestion(s)}>{s.emoji}</button>
                    : <button type="button" key={s.item.stickerId} className="emoji-cell" title={s.item.name} onClick={() => pickSuggestion(s)}>{s.item.emojis[0] || '🙂'}</button>))}
                </div>
              )}

              {botsEnabled && inlineTrig && !inlineClosed && !editingId && (
                <InlineResults
                  botUsername={inlineTrig.botUsername}
                  query={inlineTrig.query}
                  chatId={selectedChatId}
                  disabled={sending}
                  onPick={pickInlineResult}
                  onClose={() => setInlineClosed(true)}
                />
              )}
              <BotCommands items={commandItems} onPick={pickCommand} />
              {kbShown && (
                <ReplyKeyboard markup={activeKb} disabled={sending} onPress={pressReplyKey} />
              )}

              <div className={`composer-row ${draft.trim() || pendingFiles.length ? 'has-draft' : ''}`}>
                <input
                  ref={fileInputRef}
                  type="file"
                  multiple
                  hidden
                  onChange={(e) => { addFiles(e.target.files); e.target.value = ''; }}
                />
                <div className="composer-pill">
                  <button type="button" className="composer-tool" onClick={() => setEmojiOpen((v) => !v)} aria-label="Эмодзи и стикеры" aria-expanded={emojiOpen} title="Эмодзи и стикеры">
                    <Icon name="smile" size={22} />
                  </button>
                  <textarea
                    ref={draftRef}
                    aria-label="Сообщение"
                    value={draft}
                    onChange={onDraftChange}
                    onPaste={(e) => {
                      // #634: файлы/картинки из буфера идут как вложения, текст — обычной вставкой.
                      const files = pastedFiles(e.clipboardData);
                      if (!files.length) return;
                      if (!e.clipboardData.getData('text/plain')) e.preventDefault();
                      addFiles(files);
                    }}
                    onSelect={(e) => setCaret(e.target.selectionStart)}
                    onKeyDown={(e) => {
                      if (e.key === 'Escape') {
                        if (emojiOpen) { setEmojiOpen(false); return; }
                        // #693: Esc закрывает панели ботов только когда они открыты
                        if (commandsOpen) { setCommandsOpen(false); return; }
                        if (commandItems?.length) { setCmdHintClosed(true); return; }
                        if (inlineTrig && !inlineClosed) { setInlineClosed(true); return; }
                        // #658: Escape в режиме редактирования отменяет правку.
                        if (editingId) { cancelEdit(); }
                        return;
                      }
                      // #693: Tab при видимых подсказках «/» подставляет первую команду; Enter отправляет набранное
                      if (e.key === 'Tab' && !e.shiftKey && !commandsOpen && cmdTrigger !== null && commandItems?.length) {
                        e.preventDefault();
                        pickCommand(commandItems[0]);
                        return;
                      }
                      if (e.key === 'Enter' && !e.shiftKey) {
                        e.preventDefault();
                        sendMessage();
                      }
                    }}
                    rows={1}
                    placeholder={activeKb?.placeholder || 'Сообщение'}
                  />
                  {chatHasBot && (
                    <button type="button" className="composer-tool bot-tool" onClick={() => setCommandsOpen((v) => !v)} aria-label="Команды бота" aria-expanded={commandsOpen} title="Команды">/</button>
                  )}
                  {activeKb?.kind === 'keyboard' && (
                    <button type="button" className="composer-tool bot-tool" onClick={toggleKeyboard} aria-label="Клавиатура бота" aria-pressed={kbShown} title="Клавиатура бота">⌨</button>
                  )}
                  <button type="button" className="composer-tool" onClick={() => { const why = reasonFor(myParticipant?.restrictions, 'media'); if (why) showToast(why); else fileInputRef.current?.click(); }} aria-label="Прикрепить файл" title="Прикрепить файл">
                    <Icon name="attach" size={22} />
                  </button>
                </div>
                {/* #542: кнопка записи голосового сообщения */}
                <VoiceRecorderUI
                  onSend={handleVoiceRecorded}
                  onCancel={handleVoiceCancel}
                  disabled={sending || !selectedChatId}
                />
                {/* #543: кнопка записи видеосообщения-«кружка» */}
                <VideoRecorderUI
                  onSend={handleVideoRecorded}
                  onCancel={handleVideoCancel}
                  disabled={sending || !selectedChatId}
                />
                <button type="submit" className="composer-send" disabled={sending || (!draft.trim() && !pendingFiles.length)} aria-label="Отправить" title="Отправить" />
              </div>
            </form>
          </>
        )}
      </main>

      {/* Нижняя навигация (мобильный редизайн) */}
      <nav className="bottom-nav" aria-label="Основная навигация">
        <button type="button" className={!selectedChatId ? 'active' : ''} onClick={closeChat}>
          <span className="nav-pill">
            <Icon name="chat" className="nav-icon" size={22} />
          </span>
          Чаты
        </button>
        <button type="button" onClick={openProfile}>
          <Icon name="user" className="nav-icon" size={22} />
          Профиль
        </button>
        <button type="button" onClick={() => setSettingsOpen(true)}>
          <Icon name="settings" className="nav-icon" size={22} />
          Настройки
        </button>
      </nav>

      {/* #633: профиль пользователя — по клику на аватар/имя собеседника в шапке. */}
      {contactProfile && (
        <div className="modal-backdrop" onClick={() => setContactProfile(null)}>
          <div className="modal contact-modal" onClick={(e) => e.stopPropagation()}>
            <div className="modal-header">
              <h2>Профиль собеседника</h2>
              <button type="button" className="icon-button" onClick={() => setContactProfile(null)} aria-label="Закрыть"><Icon name="close" /></button>
            </div>
            <div className="profile-card">
              <Avatar
                profile={contactProfile}
                name={userLabel(contactProfile, contactProfile.id)}
                sizeClass="large-avatar"
                showPresence
              />
              <div>
                <strong>{userLabel(contactProfile, contactProfile.id)}</strong>
                <small>{contactProfile.username ? `@${contactProfile.username}` : ''}</small>
                <small>{presenceText(contactProfile)}</small>
                {contactProfile.statusText && <small className="status-line">«{contactProfile.statusText}»</small>}
              </div>
            </div>
            <button type="button" className="primary-button" onClick={() => startDirectWith(contactProfile)}>
              Написать
            </button>
            <div className="field contact-override">
              <span className="field-caption">Для меня (видно только вам)</span>
              <input ref={ovAvatarInputRef} type="file" accept="image/jpeg,image/png,image/webp,.jpg,.jpeg,.png,.webp" hidden onChange={onContactAvatarFile} />
              <div className="row">
                <button type="button" className="secondary-button" onClick={renameContactForMe} disabled={ovBusy}>
                  Изменить имя для меня
                </button>
                <button type="button" className="secondary-button" onClick={() => ovAvatarInputRef.current?.click()} disabled={ovBusy}>
                  Задать фото для меня
                </button>
              </div>
              {(contactOv[contactProfile.id]?.displayName || contactOv[contactProfile.id]?.avatarUrl) && (
                <div className="row">
                  {contactOv[contactProfile.id]?.displayName && (
                    <button type="button" className="link-button danger" disabled={ovBusy}
                      onClick={() => runOverrideAction(() => api.setContactName(contactProfile.id, ''))}>
                      Сбросить имя
                    </button>
                  )}
                  {contactOv[contactProfile.id]?.avatarUrl && (
                    <button type="button" className="link-button danger" disabled={ovBusy}
                      onClick={() => runOverrideAction(() => api.resetContactAvatar(contactProfile.id))}>
                      Сбросить фото
                    </button>
                  )}
                </div>
              )}
              {ovBusy && <span className="muted small-text">Сохраняем…</span>}
              {ovError && <div className="alert alert-error">{ovError}</div>}
            </div>
            <p className="modal-note">
              Информация о чате (участники, роли, форум) — по кнопке ⓘ в шапке.
            </p>
          </div>
        </div>
      )}

      {profileOpen && (
        <div className="modal-backdrop" onClick={() => setProfileOpen(false)}>
          <div className="modal" onClick={(e) => e.stopPropagation()}>
            <div className="modal-header">
              <h2>Мой профиль</h2>
              <button type="button" className="icon-button" onClick={() => setProfileOpen(false)} aria-label="Закрыть"><Icon name="close" /></button>
            </div>

            <div className="profile-card">
              <Avatar profile={user} sizeClass="large-avatar" showPresence versionBump={avatarBump} />
              <div>
                <strong>{user.displayName}</strong>
                <small>@{user.username}{presenceText(user) ? ` · ${presenceText(user)}` : ''}</small>
                {user.statusText && <small className="status-line">«{user.statusText}»</small>}
              </div>
            </div>

            <div className="field">
              <span className="field-caption">Аватарка</span>
              <input
                ref={avatarInputRef}
                type="file"
                accept="image/jpeg,image/png,image/webp,.jpg,.jpeg,.png,.webp"
                hidden
                onChange={onAvatarFile}
              />
              <div className="row">
                <button
                  type="button"
                  className="secondary-button"
                  onClick={() => avatarInputRef.current?.click()}
                  disabled={avatarBusy}
                >
                  {user.avatarUrl ? 'Сменить аватарку' : 'Загрузить аватарку'}
                </button>
                {user.avatarUrl && (
                  <button type="button" className="link-button danger" onClick={deleteAvatar} disabled={avatarBusy}>
                    Удалить аватарку
                  </button>
                )}
                {avatarBusy && <span className="muted small-text">Загружаем…</span>}
              </div>
              {avatarError && <div className="alert alert-error">{avatarError}</div>}
              <p className="modal-note">
                JPEG, PNG или WebP до 10 МБ. Аватарка отдаётся публично по
                <code> /api/public/avatars/…</code> — её видят участники ваших чатов.
              </p>
            </div>

            <ProfilePhotos
              meId={user.id}
              chats={chats}
              chatLabel={(c) => chatTitle(c, meId, usersById)}
              refreshKey={avatarBump}
              onProfile={(p) => { applyUserProfile(p); setAvatarBump((b) => b + 1); }}
              onToast={showToast}
            />

            <form onSubmit={saveProfile}>
              <label>
                Отображаемое имя
                <input value={profileName} onChange={(e) => setProfileName(e.target.value)} maxLength={128} />
              </label>
              <label>
                Статус
                <input
                  aria-label="Статус"
                  value={profileStatus}
                  onChange={(e) => setProfileStatus(e.target.value)}
                  maxLength={255}
                  placeholder="Например: в работе, не беспокоить"
                />
              </label>
              <small className="muted counter">{255 - profileStatus.length} из 255</small>
              <button type="submit" className="primary-button" disabled={profileSaving || !profileName.trim()}>
                {profileSaving ? 'Сохраняем…' : 'Сохранить'}
              </button>
            </form>
            <p className="modal-note">
              Пустой статус очищает его. Статус — обычный текст без HTML и управляющих символов, до 255 символов.
            </p>

            <p className="modal-note">
              Собеседник может найти вас поиском по @nickname в диалоге «Новый чат» —
              там же виден ваш онлайн. Статус «онлайн» держится, пока открыта
              SSE-подписка (heartbeat каждые ~30 с); после закрытия вкладки
              собеседники видят «был(а)…» из БД.
            </p>

            <button type="button" className="secondary-button" onClick={() => { setProfileOpen(false); setEmojiManagerOpen(true); }}>
              Смайлики и стикеры
            </button>

            <button type="button" className="danger-button" onClick={logout}>
              Выйти (локально)
            </button>
            <small className="muted">Logout-эндпоинта в бэке нет: выход очищает токен в браузере, refresh-cookie перезапишет следующий вход.</small>
          </div>
        </div>
      )}

      {settingsOpen && (
        <div className="modal-backdrop" onClick={() => setSettingsOpen(false)}>
          <div className="modal settings-sheet" onClick={(e) => e.stopPropagation()}>
            <div className="modal-header">
              <h2>Настройки</h2>
              <button type="button" className="icon-button" onClick={() => setSettingsOpen(false)} aria-label="Закрыть"><Icon name="close" /></button>
            </div>
            <section className="settings-card">
              <h3>Внешний вид</h3>
              <span className="settings-group-label">Тема</span>
              <div className="settings-choices">
                {THEME_MODES.map((mode) => (
                  <button
                    key={mode}
                    type="button"
                    className={`settings-choice ${themeMode === mode ? 'active' : ''}`}
                    aria-pressed={themeMode === mode}
                    onClick={() => setThemeMode(mode)}
                  >
                    {THEME_MODE_LABELS[mode]}
                  </button>
                ))}
              </div>
              <span className="settings-group-label">Размер текста</span>
              <div className="settings-choices">
                {Object.keys(FONT_SIZES).map((size) => (
                  <button
                    key={size}
                    type="button"
                    className={`settings-choice ${fontSize === size ? 'active' : ''}`}
                    aria-pressed={fontSize === size}
                    onClick={() => setFontSize(size)}
                  >
                    {FONT_SIZE_LABELS[size]}
                  </button>
                ))}
              </div>
            </section>
            <section className="settings-card">
              <h3>Общение</h3>
              <button type="button" className="settings-row" onClick={() => { setSettingsOpen(false); setEmojiManagerOpen(true); }}>
                <span>Смайлики и стикеры</span>
                <span className="muted"><Icon name="next" size={16} /></span>
              </button>
              <button type="button" className="settings-row" onClick={() => { setSettingsOpen(false); setSessionsOpen(true); }}>
                <span>Устройства</span>
                <span className="muted"><Icon name="next" size={16} /></span>
              </button>
              <button type="button" className="settings-row" onClick={() => { setSettingsOpen(false); setChangePasswordOpen(true); }}>
                <span>Сменить пароль</span>
                <span className="muted"><Icon name="next" size={16} /></span>
              </button>
            </section>
            <section className="settings-card">
              <h3>Уведомления</h3>
              <ReleaseNotesToggle onToast={showToast} />
            </section>
            <button type="button" className="danger-button" onClick={logout}>Выйти (локально)</button>
          </div>
        </div>
      )}

      {sessionsOpen && (
        <SessionsManager
          onClose={() => setSessionsOpen(false)}
          onLoggedOut={() => { setSessionsOpen(false); logout(); }}
          onToast={showToast}
        />
      )}

      {changePasswordOpen && <ChangePasswordForm onClose={() => setChangePasswordOpen(false)} onToast={showToast} />}

      {emojiManagerOpen && <EmojiManager selfId={meId} onClose={() => setEmojiManagerOpen(false)} onToast={showToast} />}

      {/* #538/#658: контекстное меню сообщения — по тапу по строке сообщения. */}
      {msgMenu && (
        <>
          <div
            className="menu-backdrop"
            onClick={() => setMsgMenu(null)}
            onContextMenu={(e) => { e.preventDefault(); setMsgMenu(null); }}
          />
          <div
            className="context-menu"
            style={{
              left: Math.max(8, Math.min(msgMenu.x, (typeof window !== 'undefined' ? window.innerWidth : 1024) - 230)),
              top: Math.max(8, Math.min(msgMenu.y, (typeof window !== 'undefined' ? window.innerHeight : 768) - 260)),
            }}
          >
            <button type="button" onClick={() => { setReplyTo(msgMenu.message); setMsgMenu(null); }}>
              Ответить
            </button>
            {msgMenu.message.senderId === meId && !msgMenu.message.deleted && (
              <>
                <button type="button" onClick={() => { startEdit(msgMenu.message); setMsgMenu(null); }}>
                  Редактировать
                </button>
                {/* #658: удаление — тоже из контекстного меню (раньше было ссылкой под сообщением). */}
                <button type="button" className="danger" onClick={() => { deleteMessage(msgMenu.message); setMsgMenu(null); }}>
                  Удалить
                </button>
              </>
            )}
            <button type="button" onClick={() => { setForwardMsg(msgMenu.message); setMsgMenu(null); }}>
              Переслать
            </button>
            {msgMenu.message.body && !msgMenu.message.nonce && (
              <button type="button" onClick={() => { copyMessageText(msgMenu.message); setMsgMenu(null); }}>
                Копировать текст
              </button>
            )}
            {canModerateChat && (
              msgMenu.message.id === pinnedMessageId ? (
                <button type="button" onClick={() => { unpinMessageAction(); setMsgMenu(null); }}>
                  Открепить
                </button>
              ) : (
                <button type="button" onClick={() => { pinMessageAction(msgMenu.message); setMsgMenu(null); }}>
                  Закрепить
                </button>
              )
            )}
          </div>
        </>
      )}

      {/* #540: контекстное меню чата (кнопка ⋮ / правый клик): папка, закрепление. */}
      {chatMenu &&
        (() => {
          const menuChat = chats.find((c) => c.id === chatMenu.chatId);
          if (!menuChat) return null;
          return (
            <>
              <div
                className="menu-backdrop"
                onClick={() => setChatMenu(null)}
                onContextMenu={(e) => { e.preventDefault(); setChatMenu(null); }}
              />
              <div
                className="context-menu"
                style={{
                  left: Math.max(8, Math.min(chatMenu.x, (typeof window !== 'undefined' ? window.innerWidth : 1024) - 230)),
                  top: Math.max(8, Math.min(chatMenu.y, (typeof window !== 'undefined' ? window.innerHeight : 768) - 140)),
                }}
              >
                <button type="button" onClick={() => { setFolderPickerChatId(menuChat.id); setChatMenu(null); }}>
                  Перенести в папку
                </button>
                {/* #544: обои — личные фоны (цвет/градиент/картинка), видны только владельцу */}
                <button type="button" onClick={() => { setBgEditor({ chatId: menuChat.id }); setChatMenu(null); }}>
                  Оформление чата
                </button>
                {menuChat.pinnedAt ? (
                  <button type="button" onClick={() => togglePinChatAction(menuChat)}>
                    Открепить
                  </button>
                ) : (
                  <button type="button" onClick={() => togglePinChatAction(menuChat)}>
                    Закрепить
                  </button>
                )}
              </div>
            </>
          );
        })()}

      {folderManageOpen && (
        <FolderManageModal
          folders={folders}
          busy={folderBusy}
          onClose={() => setFolderManageOpen(false)}
          onCreate={createFolder}
          onRename={renameFolder}
          onDelete={deleteFolder}
        />
      )}

      {folderPickerChatId && (
        <FolderPickerModal
          folders={folders}
          currentFolderId={chats.find((c) => c.id === folderPickerChatId)?.chatFolderId ?? null}
          busy={folderBusy}
          onClose={() => setFolderPickerChatId(null)}
          onPick={(folderId) => assignChatFolderAction(folderPickerChatId, folderId)}
        />
      )}

      {/* #544: оформление чата — обои из меню чата (⋮ в списке). */}
      {bgEditor &&
        (() => {
          const bgChat = chats.find((c) => c.id === bgEditor.chatId);
          if (!bgChat) return null;
          const myRole = (bgChat.participants || []).find((p) => p.userId === meId)?.role;
          const canManage = bgChat.type === 'GROUP' && (myRole === 'OWNER' || myRole === 'ADMIN');
          const initial = parseBackgroundSpec(
            chatBackgrounds.find((b) => b.chatId === bgEditor.chatId)?.spec || chatBackgrounds.find((b) => !b.chatId)?.spec,
          );
          return (
            <ChatBackgroundModal
              chatTitle={chatTitle(bgChat, meId, usersById)}
              initialSpec={initial}
              canManageWallpaper={canManage}
              wallpaperHidden={bgChat.wallpaperHidden}
              busy={bgBusy}
              onClose={() => setBgEditor(null)}
              onSave={saveChatBackgroundAction}
              onReset={resetChatBackgroundAction}
              onSetWallpaper={(spec) => setChatWallpaperAction(bgEditor.chatId, spec)}
              onResetWallpaper={() => resetChatWallpaperAction(bgEditor.chatId)}
              onToggleWallpaperHidden={(hidden) => toggleWallpaperHiddenAction(bgEditor.chatId, hidden)}
            />
          );
        })()}

      {forwardMsg && (
        <ForwardModal
          chats={chats}
          meId={meId}
          usersById={usersById}
          message={forwardMsg}
          busy={forwardBusy}
          onClose={() => setForwardMsg(null)}
          onForward={forwardMessageAction}
        />
      )}

      {inlinePicker && (
        <ForwardModal
          chats={chats}
          meId={meId}
          usersById={usersById}
          message={null}
          title="Выберите чат"
          busy={false}
          onClose={() => setInlinePicker(null)}
          onForward={async (chatId) => {
            const text = inlineText(inlinePicker.botUsername, inlinePicker.query);
            setInlinePicker(null);
            await openChat(chatId);
            setDraft(text);
            draftRef.current?.focus();
          }}
        />
      )}

      {newChatOpen && (
        <NewChatModal
          meId={meId}
          onClose={() => setNewChatOpen(false)}
          onCreated={handleChatCreated}
          onError={showToast}
          onProfiles={seedUsers}
        />
      )}

      {lightbox && (
        <ImageLightbox
          items={lightbox.items}
          index={lightbox.index}
          onIndex={(i) => setLightbox((v) => (v ? { ...v, index: i } : null))}
          onClose={() => setLightbox(null)}
          onError={showToast}
        />
      )}

      {toast && <div className="toast">{toast}</div>}
    </div>
  );
}
