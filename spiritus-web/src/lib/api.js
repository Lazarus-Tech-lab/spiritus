// API-клиент spiritus. Контракты — DTO бэкенда (spiritus-app web/dto):
//   AuthResponse       { id, username, displayName, accessToken, tokenType, expiresIn }
//                      (профильные поля тут нет — полный профиль даёт GET /api/users/me)
//   ChatResponse       { id, type, title, createdAt, updatedAt, participants:[ParticipantResponse], lastMessage, unreadCount }
//   ParticipantResponse{ userId, username, displayName, avatarUrl, statusText, online, lastSeenAt, role, joinedAt }
//   Боты (#690): UserResponse/ParticipantResponse несут kind ('USER'|'BOT'|'SYSTEM'), isBot, isSystem;
//                MessageResponse — replyMarkup (inline-клавиатура|null), chatSeq (сквозной номер в чате).
//   #710: botDescription (string|null) в UserResponse и ParticipantResponse — описание бота из /setdescription;
//                null у не-ботов, без описания и в поиске/контактах. Только чтение.
//   ChatPageResponse   { items, nextCursor }
//   MessageResponse    { id, chatId, senderId, body|null, createdAt, editedAt, deletedAt, deleted,
//                        stickerId, stickerPackId, nonce, expiresAt, readByMe, readCount, isReadByAll,
//                        parentMessageId, forwardedFrom*, replyTo: ReplyPreview|null, reactions:[...],
//                        poll: PollResponse|null, linkPreview: LinkPreviewResponse|null,
//                        call: CallInfo|null, quoteText, quoteOffset, topicId, attachments:[...] }
//   ReplyPreview       { id, senderId, senderDisplayName, body, nonce, kind, deleted }
//   LinkPreviewResponse{ url, title, description, siteName, imageUrl } — imageUrl: относительный путь (нужен Bearer)
//   MessagePageResponse{ items, nextCursor }
//   AttachmentResponse { id, messageId, uploaderId, kind, fileName, contentType, sizeBytes, durationSec,
//                        stickerId, stickerPackId, processingStatus, processedContentType, processedSizeBytes,
//                        createdAt, waveform, listenedByMe, listened, transcription, ... }
//   UserResponse       { id, username, displayName, avatarUrl, statusText, online, lastSeenAt, nowPlaying ("Artist — Title"|null), updatedAt }
//   UpdateProfileRequest { displayName?, statusText? } — statusText: null = без изменений, "" = очистить
//   ErrorResponse      { code, message, details[], timestamp, path }
//
// Профиль и поиск:
//   GET    /api/users/search?q=<prefix>  — префикс username без учёта регистра (min 1 симв.,
//                                          ведущий '@' срезается сервером), limit 20, без себя; пустой запрос — 400
//   POST   /api/users/me/avatar          — multipart "file": JPEG/PNG/WebP ≤10 МБ -> UserResponse
//   DELETE /api/users/me/avatar          — убрать аватарку -> UserResponse
//   GET    /api/public/avatars/{userId}  — публичная отдача аватарки (без токена; avatarUrl на это и указывает)
//
// Presence (#93): online ставит только клиент на переднем плане (POST /api/users/me/presence, TTL ~150 с),
// при уходе в фон снимает (DELETE) и сервер пишет lastSeenAt. SSE-соединение presence больше не держит.
//
// Авторизация: access JWT (Bearer, 15 мин) хранится в localStorage, refresh — httpOnly cookie.
// При 401 один раз вызываем POST /api/auth/refresh (single-flight) и повторяем запрос.
// Logout-эндпоинта в бэке нет: выход — только локальная очистка токена.

// Base URL API. По умолчанию пусто — запросы идут на тот же origin (/api/...),
// а адрес API-сервера задаёт прокси в vite.config.js (proxy['/api'].target).
// Прямое подключение — через переменную окружения VITE_API_BASE_URL (тогда
// нужен CORS на стороне API).
const baseUrl = import.meta.env.VITE_API_BASE_URL || '';

const TOKEN_KEY = 'spiritus.accessToken';
const USER_KEY = 'spiritus.user';

export class ApiError extends Error {
  constructor(status, code, message, details = []) {
    super(message);
    this.status = status;
    this.code = code;
    this.details = details;
  }
}

function isAuthPath(path) {
  return path.startsWith('/api/auth/');
}

async function parseError(res, path) {
  let data = null;
  try {
    data = await res.json();
  } catch {
    data = null;
  }
  // #254: лимит закреплённых чатов — понятный текст вместо служебного сообщения сервера.
  if (data && data.code === 'err_pin_limit') {
    const max = (data.details && data.details[0]) || '10';
    return new ApiError(res.status, data.code, `Можно закрепить не больше ${max} чатов. Открепите один, чтобы закрепить другой.`, data.details || []);
  }
  if (data && (data.message || data.code)) {
    return new ApiError(res.status, data.code || 'err_http', data.message || data.code, data.details || []);
  }
  return new ApiError(res.status, 'err_http', `HTTP ${res.status} (${path})`, []);
}

class ApiClient {
  constructor() {
    this.accessToken = localStorage.getItem(TOKEN_KEY) || null;
    this.onTokenChange = null; // (authResponse) => void
    this.onAuthExpired = null; // () => void
    this._refreshPromise = null;
  }

  setSession(auth) {
    if (!auth) return;
    this.accessToken = auth.accessToken;
    localStorage.setItem(TOKEN_KEY, auth.accessToken);
    // AuthResponse не содержит профильных полей; при refresh не затираем уже
    // загруженный обогащённый профиль (avatarUrl/statusText/online/...) из /api/users/me.
    const prev = this.storedUser();
    const base = prev && prev.id === auth.id ? prev : {};
    localStorage.setItem(
      USER_KEY,
      JSON.stringify({
        ...base,
        id: auth.id,
        username: auth.username,
        displayName: auth.displayName,
      }),
    );
    this.onTokenChange?.(auth);
  }

  /** Запомнить полный профиль (ответ /api/users/me и т.п.) в localStorage. */
  storeProfile(profile) {
    if (!profile?.id) return;
    try {
      localStorage.setItem(USER_KEY, JSON.stringify(profile));
    } catch {
      // localStorage недоступен — сессия просто не переживёт перезагрузку.
    }
  }

  storedUser() {
    try {
      const raw = localStorage.getItem(USER_KEY);
      return raw ? JSON.parse(raw) : null;
    } catch {
      return null;
    }
  }

  clearSession() {
    this.accessToken = null;
    localStorage.removeItem(TOKEN_KEY);
    localStorage.removeItem(USER_KEY);
  }

  /** Ротация refresh-токена по httpOnly cookie. Single-flight: параллельные 401 делят один вызов. */
  refresh() {
    if (!this._refreshPromise) {
      this._refreshPromise = (async () => {
        const res = await fetch(baseUrl + '/api/auth/refresh', {
          method: 'POST',
          credentials: 'include',
        });
        if (!res.ok) throw await parseError(res, '/api/auth/refresh');
        const auth = await res.json();
        this.setSession(auth);
        return auth;
      })().finally(() => {
        this._refreshPromise = null;
      });
    }
    return this._refreshPromise;
  }

  async tryRefresh() {
    try {
      return await this.refresh();
    } catch {
      return null;
    }
  }

  _headers(json) {
    const headers = {};
    if (json) headers['Content-Type'] = 'application/json';
    if (this.accessToken) headers.Authorization = `Bearer ${this.accessToken}`;
    return headers;
  }

  async _fetch(path, makeInit) {
    // Для абсолютных путей (http/https) — как раньше, без префикса baseUrl.
    if (/^https?:\/\//i.test(path)) {
      let res = await fetch(path, makeInit());
      if (res.status === 401 && !isAuthPath(path)) {
        try {
          await this.refresh();
        } catch {
          this.onAuthExpired?.();
          throw new ApiError(401, 'err_unauthorized', 'Сессия истекла. Войдите снова.', []);
        }
        res = await fetch(path, makeInit());
      }
      return res;
    }
    // Для относительных путей — преpendнем baseUrl.
    let res = await fetch(baseUrl + path, makeInit());
    if (res.status === 401 && !isAuthPath(path)) {
      try {
        await this.refresh();
      } catch {
        this.onAuthExpired?.();
        throw new ApiError(401, 'err_unauthorized', 'Сессия истекла. Войдите снова.', []);
      }
      res = await fetch(baseUrl + path, makeInit());
    }
    return res;
  }

  async request(path, { method = 'GET', body } = {}) {
    const res = await this._fetch(path, () => ({
      method,
      headers: this._headers(body !== undefined),
      credentials: 'include',
      body: body !== undefined ? JSON.stringify(body) : undefined,
    }));
    if (res.status === 204) return null;
    if (!res.ok) throw await parseError(res, path);
    return res.json();
  }

  get(path) {
    return this.request(path, { method: 'GET' });
  }

  post(path, body) {
    return this.request(path, { method: 'POST', body: body ?? {} });
  }

  patch(path, body) {
    return this.request(path, { method: 'PATCH', body });
  }

  // #327: PUT (голос в опросе)
  put(path, body) {
    return this.request(path, { method: 'PUT', body });
  }

  del(path) {
    return this.request(path, { method: 'DELETE' });
  }

  // --- Сессии устройств (#550, бэк #252) ---

  /** Активные сессии: [{id, deviceName, userAgent, ipAddress, lastActivityAt, expiresAt, createdAt, current}]. */
  listSessions() {
    return this.get('/api/auth/sessions');
  }

  /** Завершить свою сессию (204); если это текущая — бэк чистит refresh-cookie. */
  revokeSession(sessionId) {
    return this.del(`/api/auth/sessions/${sessionId}`);
  }

  /** Смена пароля (#704): 204; err_wrong_password / err_validation (400). Другие сессии бэк отзывает. */
  changePassword(currentPassword, newPassword) {
    return this.post('/api/users/me/password', { currentPassword, newPassword });
  }

  /** Завершить все сессии, включая текущую (204). */
  logoutAll() {
    return this.post('/api/auth/logout-all');
  }

  // --- Presence (#93) ---

  /** «Я на переднем плане»: продлевает online (TTL на сервере ~150 с, шлём раз в ~60 с). */
  presenceOn() {
    return this.post('/api/users/me/presence');
  }

  /** «Я ушёл в фон»: снимает online, сервер записывает lastSeenAt. */
  presenceOff() {
    return this.del('/api/users/me/presence');
  }

  // --- Реакции (#59) ---

  /** Кто поставил реакцию: [{ userId, displayName, username, avatarUrl, emoji, createdAt }], свежие сверху. */
  reactionUsers(chatId, messageId) {
    return this.get(`/api/chats/${chatId}/messages/${messageId}/reactions`);
  }

  // --- Действия с сообщениями (#538) ---

  /** PATCH /api/chats/{chatId}/messages/{messageId} — правка своего сообщения { body }. */
  editMessage(chatId, messageId, body) {
    return this.patch(`/api/chats/${chatId}/messages/${messageId}`, { body });
  }

  /** GET /api/chats/{chatId}/messages/{messageId} — одно сообщение (подтяжка по SSE message.updated/deleted). */
  getMessage(chatId, messageId) {
    return this.get(`/api/chats/${chatId}/messages/${messageId}`);
  }

  /** POST /api/chats/{chatId}/messages/forward — переслать { sourceMessageId }; сохраняет «Переслано от». */
  forwardMessage(chatId, sourceMessageId) {
    return this.post(`/api/chats/${chatId}/messages/forward`, { sourceMessageId });
  }

  /** PUT /api/chats/{chatId}/pinned-messages/{messageId} — закрепить сообщение (#7; GROUP/CHANNEL — OWNER/ADMIN). */
  pinMessage(chatId, messageId) {
    return this.put(`/api/chats/${chatId}/pinned-messages/${messageId}`);
  }

  /** DELETE /api/chats/{chatId}/pinned-messages — снять закрепление сообщения, 204. */
  unpinMessage(chatId) {
    return this.del(`/api/chats/${chatId}/pinned-messages`);
  }

  // --- Закрепление чатов (#540, по образцу Android: закреплённые сверху списка) ---

  /** PUT /api/chats/{chatId}/pin — закрепить чат у себя -> ChatResponse. Лимит: err_pin_limit. */
  pinChat(chatId) {
    return this.put(`/api/chats/${chatId}/pin`);
  }

  /** DELETE /api/chats/{chatId}/pin — открепить чат -> ChatResponse. */
  unpinChat(chatId) {
    return this.del(`/api/chats/${chatId}/pin`);
  }

  // --- Папки чатов (#540; UserController + PATCH /api/chats/{chatId}/folder) ---

  /** GET /api/users/me/chat-folders -> ChatFolderResponse[] { id, title, color, sortOrder, chatCount, … }. */
  chatFolders() {
    return this.get('/api/users/me/chat-folders');
  }

  /** POST /api/users/me/chat-folders { title, color?, sortOrder? } -> ChatFolderResponse (201). До 10 папок. */
  createChatFolder({ title, color, sortOrder } = {}) {
    const body = { title };
    if (color !== undefined) body.color = color;
    if (sortOrder !== undefined) body.sortOrder = sortOrder;
    return this.post('/api/users/me/chat-folders', body);
  }

  /** PATCH /api/users/me/chat-folders/{folderId} — переименовать/перекрасить/пересортировать -> ChatFolderResponse. */
  updateChatFolder(folderId, { title, color, sortOrder } = {}) {
    const body = {};
    if (title !== undefined) body.title = title;
    if (color !== undefined) body.color = color;
    if (sortOrder !== undefined) body.sortOrder = sortOrder;
    return this.patch(`/api/users/me/chat-folders/${folderId}`, body);
  }

  /** DELETE /api/users/me/chat-folders/{folderId} — удалить папку, 204 (чаты остаются без папки). */
  deleteChatFolder(folderId) {
    return this.del(`/api/users/me/chat-folders/${folderId}`);
  }

  /** PATCH /api/chats/{chatId}/folder { folderId|null } — перенести чат в папку/«Без папки» -> ChatResponse. */
  assignChatFolder(chatId, folderId) {
    return this.patch(`/api/chats/${chatId}/folder`, { folderId: folderId ?? null });
  }

  // --- Обои чатов (#544; UserController /me/backgrounds + ChatWallpaperController #405) ---

  /** #549/#30: GET /api/invite-links/{token} -> {chatId, type, title, avatarUrl, participantsCount, alreadyMember}. */
  previewInviteLink(token) {
    return this.get(`/api/invite-links/${encodeURIComponent(token)}`);
  }

  /** #549/#30: POST /api/invite-links/{token}/join -> ChatResponse. */
  joinByInviteLink(token) {
    return this.post(`/api/invite-links/${encodeURIComponent(token)}/join`);
  }

  /** #572: POST /api/chats/{chatId}/invite/accept -> ChatResponse (адресат вступает/подписывается). */
  acceptInvite(chatId) {
    return this.post(`/api/chats/${chatId}/invite/accept`);
  }

  /** #572: POST /api/chats/{chatId}/invite/decline -> 204. */
  declineInvite(chatId) {
    return this.post(`/api/chats/${chatId}/invite/decline`);
  }

  /** GET /api/users/me/backgrounds ->[{ chatId|null, spec, updatedAt }] — общий (chatId=null) и свои по чатам. */
  backgrounds() {
    return this.get('/api/users/me/backgrounds');
  }

  /** PUT /api/users/me/backgrounds/{target} { spec } — target = 'default' (общий) или UUID чата; spec ≤2000 симв. */
  setBackground(target, spec) {
    return this.put(`/api/users/me/backgrounds/${target}`, { spec });
  }

  /** DELETE /api/users/me/backgrounds/{target} → 204 — сброс (для чата — вернуть общий). */
  resetBackground(target) {
    return this.del(`/api/users/me/backgrounds/${target}`);
  }

  /** PUT /api/chats/{chatId}/wallpaper { spec } — фон чата для всех (OWNER/ADMIN), #405. */
  setChatWallpaper(chatId, spec) {
    return this.put(`/api/chats/${chatId}/wallpaper`, { spec });
  }

  /** DELETE /api/chats/{chatId}/wallpaper — убрать фон чата (OWNER/ADMIN), 204. */
  resetChatWallpaper(chatId) {
    return this.del(`/api/chats/${chatId}/wallpaper`);
  }

  /** PUT /api/chats/{chatId}/wallpaper/hidden { hidden } — отключить/вернуть админский фон у себя, 204. */
  setChatWallpaperHidden(chatId, hidden) {
    return this.put(`/api/chats/${chatId}/wallpaper/hidden`, { hidden });
  }

  // --- Темы (форум) в группах (#424/#578) ---

  /** PATCH /api/chats/{chatId}/forum { enabled } — OWNER/ADMIN; возвращает ChatResponse (forum). */
  setForum(chatId, enabled) {
    return this.patch(`/api/chats/${chatId}/forum`, { enabled });
  }

  /** GET /api/chats/{chatId}/topics — [TopicResponse], General первой. */
  listTopics(chatId) {
    return this.get(`/api/chats/${chatId}/topics`);
  }

  /** POST /api/chats/{chatId}/topics { title, iconColor?, iconEmoji? } → 201 TopicResponse. */
  createTopic(chatId, { title, iconColor, iconEmoji } = {}) {
    return this.post(`/api/chats/${chatId}/topics`, { title, iconColor, iconEmoji });
  }

  /** PATCH /api/chats/{chatId}/topics/{topicId} { title?, iconColor?, iconEmoji?, closed? }. */
  updateTopic(chatId, topicId, fields = {}) {
    return this.patch(`/api/chats/${chatId}/topics/${topicId}`, fields);
  }

  /** DELETE /api/chats/{chatId}/topics/{topicId} → 204 (General нельзя). */
  deleteTopic(chatId, topicId) {
    return this.del(`/api/chats/${chatId}/topics/${topicId}`);
  }

  /** POST /api/chats/{chatId}/topics/{topicId}/read → 204 (граница прочтения темы). */
  readTopic(chatId, topicId) {
    return this.post(`/api/chats/${chatId}/topics/${topicId}/read`, {});
  }

  // --- Auth (без Bearer, refresh-cookie ставит сервер) ---

  async register({ username, displayName, password }) {
    const res = await fetch('/api/auth/register', {
      method: 'POST',
      headers: { 'Content-Type': 'application/json' },
      credentials: 'include',
      body: JSON.stringify({ username, displayName, password }),
    });
    if (!res.ok) throw await parseError(res, '/api/auth/register');
    const auth = await res.json();
    this.setSession(auth);
    return auth;
  }

  async login({ username, password }) {
    const res = await fetch('/api/auth/login', {
      method: 'POST',
      headers: { 'Content-Type': 'application/json' },
      credentials: 'include',
      body: JSON.stringify({ username, password }),
    });
    if (!res.ok) throw await parseError(res, '/api/auth/login');
    const auth = await res.json();
    this.setSession(auth);
    return auth;
  }

  // --- Файлы ---

  async _uploadFile(path, file) {
    const res = await this._fetch(path, () => {
      const form = new FormData();
      form.append('file', file);
      const headers = {};
      if (this.accessToken) headers.Authorization = `Bearer ${this.accessToken}`;
      return { method: 'POST', headers, credentials: 'include', body: form };
    });
    if (!res.ok) throw await parseError(res, path);
    return res.json();
  }

  /** POST /api/attachments multipart, поле "file". Возвращает AttachmentResponse (messageId=null). */
  uploadAttachment(file) {
    return this._uploadFile('/api/attachments', file);
  }

  /**
   * POST /api/attachments с поддержкой голосовых сообщений (#542).
   * @param {File} file - аудио файл
   * @param {Object} options - опции загрузки
   * @param {string} options.kind - тип вложения (VOICE, VIDEO_MESSAGE и т.д.)
   * @param {number} options.durationSec - длительность в секундах (обязательно для VOICE/VIDEO_MESSAGE)
   * @param {string} options.waveform - base64 закодированная волна (опционально)
   * @returns {Promise<Object>} AttachmentResponse
   */
  async uploadVoiceAttachment(file, { kind = 'VOICE', durationSec, waveform } = {}) {
    const res = await this._fetch('/api/attachments', () => {
      const form = new FormData();
      form.append('file', file);
      form.append('kind', kind);
      if (durationSec !== undefined && durationSec !== null) {
        form.append('durationSec', String(durationSec));
      }
      if (waveform) {
        form.append('waveform', waveform);
      }
      const headers = {};
      if (this.accessToken) headers.Authorization = `Bearer ${this.accessToken}`;
      return { method: 'POST', headers, credentials: 'include', body: form };
    });
    if (!res.ok) throw await parseError(res, '/api/attachments');
    return res.json();
  }

  /**
   * POST /api/attachments для видеосообщений-«кружков» (#543).
   * Тот же multipart, что и у голосовых: file + kind + durationSec;
   * waveform НЕ отправляем — бэкенд принимает его только для VOICE
   * (Attachment.setWaveform). durationSec обязателен, диапазон 1-180
   * (Attachment.java).
   * @param {File} file - видео файл (webm/mp4)
   * @param {Object} options
   * @param {number} options.durationSec - длительность в секундах (1-180)
   * @returns {Promise<Object>} AttachmentResponse
   */
  uploadVideoAttachment(file, { durationSec } = {}) {
    return this.uploadVoiceAttachment(file, { kind: 'VIDEO_MESSAGE', durationSec });
  }

  /** POST /api/users/me/avatar multipart "file" (JPEG/PNG/WebP ≤10 МБ). Возвращает UserResponse. */
  uploadAvatar(file) {
    return this._uploadFile('/api/users/me/avatar', file);
  }

  /** DELETE /api/users/me/avatar. Возвращает UserResponse с avatarUrl=null. */
  deleteAvatar() {
    return this.del('/api/users/me/avatar');
  }

  /** #331: GET /api/users/{id}/photos -> [{ id, url, createdAt }], новые первыми (первое — текущее). */
  userPhotos(userId) {
    return this.get(`/api/users/${userId}/photos`);
  }

  /** #331: PUT /api/users/me/photos/{photoId}/main — сделать фото основным -> UserResponse. */
  setMainPhoto(photoId) {
    return this.put(`/api/users/me/photos/${photoId}/main`);
  }

  /** #331: DELETE /api/users/me/photos/{photoId} -> UserResponse. */
  deletePhoto(photoId) {
    return this.del(`/api/users/me/photos/${photoId}`);
  }

  /** #332: GET /api/users/me/privacy/avatar -> { visibility, allowUserIds, denyUserIds, allowChatIds, denyChatIds, publicPhotoUrl }. */
  getAvatarPrivacy() {
    return this.get('/api/users/me/privacy/avatar');
  }

  /** #332: PUT /api/users/me/privacy/avatar — { visibility, allowUserIds, denyUserIds, allowChatIds, denyChatIds }. */
  setAvatarPrivacy(body) {
    return this.put('/api/users/me/privacy/avatar', body);
  }

  /** #332: POST /api/users/me/public-photo multipart `file` — публичное фото для тех, кому основное не видно. */
  uploadPublicPhoto(file) {
    return this._uploadFile('/api/users/me/public-photo', file);
  }

  /** #332: DELETE /api/users/me/public-photo. */
  deletePublicPhoto() {
    return this.del('/api/users/me/public-photo');
  }

  /** #548: GET /api/users/me/contact-overrides -> [{ userId, displayName, avatarUrl, updatedAt }]. */
  contactOverrides() {
    return this.get('/api/users/me/contact-overrides');
  }

  /** #548: PUT /api/users/{id}/contact/name { displayName } — своё имя («» — сброс) -> UserResponse. */
  setContactName(userId, displayName) {
    return this.put(`/api/users/${userId}/contact/name`, { displayName });
  }

  /** #548: POST /api/users/{id}/contact/avatar multipart `file` — своё фото -> UserResponse. */
  setContactAvatar(userId, file) {
    return this._uploadFile(`/api/users/${userId}/contact/avatar`, file);
  }

  /** #548: DELETE /api/users/{id}/contact/avatar — сброс своего фото -> UserResponse. */
  resetContactAvatar(userId) {
    return this.del(`/api/users/${userId}/contact/avatar`);
  }

  /** #504: PUT /api/users/{id}/contact — добавить в контакты (name необязателен), 204. */
  addContact(userId, name) {
    return this.put(`/api/users/${userId}/contact`, name ? { name } : {});
  }

  /** #504: DELETE /api/users/{id}/contact — убрать из контактов, 204. */
  removeContact(userId) {
    return this.del(`/api/users/${userId}/contact`);
  }

  /** #504: GET /api/users/me/contacts?cursor=&limit= -> { items: UserResponse[], nextCursor }. */
  contacts(cursor, limit = 50) {
    const qs = new URLSearchParams({ limit: String(limit) });
    if (cursor) qs.set('cursor', cursor);
    return this.get(`/api/users/me/contacts?${qs.toString()}`);
  }

  /**
   * GET /api/users/search?q=... — поиск по префиксу username (без учёта регистра,
   * до 20 результатов, без себя). Пустой запрос бэк отклоняет 400 — вызывающий
   * код не должен дергать поиск с пустой строкой.
   */
  async searchUsers(query) {
    const qs = new URLSearchParams({ q: query });
    const result = await this.get(`/api/users/search?${qs.toString()}`);
    return Array.isArray(result) ? result : [];
  }

  // #319: картинка своего смайлика / стикера — с токеном, как вложения.
  // #511: rev (из StickerResponse) в ?v= — кэш-бастинг при замене картинки.
  async downloadStickerBlob(packId, stickerId, rev) {
    const path = `/api/sticker-packs/${packId}/stickers/${stickerId}/content?v=${rev || 0}`;
    const res = await this._fetch(path, () => ({
      method: 'GET',
      headers: this._headers(false),
      credentials: 'include',
    }));
    if (!res.ok) throw await parseError(res, path);
    return res.blob();
  }

  // #457: стикеры/смайлики. StickerResponse += name, emojis[], keywords[];
  // kind = 'STICKER' | 'EMOJI' (без kind — все паки, как раньше).
  /** GET /api/sticker-packs?search=&kind= — каталог публичных паков. */
  async listStickerPacks({ search, kind } = {}) {
    const qs = new URLSearchParams();
    if (search) qs.set('search', search);
    if (kind) qs.set('kind', kind);
    const s = qs.toString();
    const result = await this.get(`/api/sticker-packs${s ? `?${s}` : ''}`);
    return Array.isArray(result) ? result : [];
  }

  /** GET /api/users/me/sticker-packs?kind= — установленные паки. */
  async listMyStickerPacks(kind) {
    const result = await this.get(`/api/users/me/sticker-packs${kind ? `?kind=${encodeURIComponent(kind)}` : ''}`);
    return Array.isArray(result) ? result : [];
  }

  /** GET /api/sticker-packs/{packId} -> { pack, stickers[] } (#463: содержимое пака для панели). */
  stickerPackDetail(packId) {
    return this.get(`/api/sticker-packs/${packId}`);
  }

  /** PATCH /api/sticker-packs/{packId}/stickers/{stickerId} { name?, emojis?, keywords? } -> StickerResponse. */
  updateSticker(packId, stickerId, { name, emojis, keywords } = {}) {
    const body = {};
    if (name !== undefined) body.name = name;
    if (emojis !== undefined) body.emojis = emojis;
    if (keywords !== undefined) body.keywords = keywords;
    return this.patch(`/api/sticker-packs/${packId}/stickers/${stickerId}`, body);
  }

  /** PUT /api/sticker-packs/order?kind=STICKER|EMOJI { packIds } -> 204. */
  reorderStickerPacks(kind, packIds) {
    return this.put(`/api/sticker-packs/order?kind=${encodeURIComponent(kind)}`, { packIds });
  }

  /** #527: POST /api/sticker-packs { title, description?, isPublic, kind? } -> StickerPackResponse (сразу установлен себе). */
  createStickerPack({ title, description, isPublic = false, kind } = {}) {
    const body = { title, isPublic };
    if (description) body.description = description;
    if (kind) body.kind = kind;
    return this.post('/api/sticker-packs', body);
  }

  /** #527: PATCH /api/sticker-packs/{packId} { title?, description?, previewStickerId?, isPublic? }. */
  updateStickerPack(packId, fields = {}) {
    return this.patch(`/api/sticker-packs/${packId}`, fields);
  }

  /** #527: DELETE /api/sticker-packs/{packId} — soft-delete своего пака. */
  deleteStickerPack(packId) {
    return this.del(`/api/sticker-packs/${packId}`);
  }

  /** #527: POST /api/sticker-packs/{packId}/install — добавить себе. */
  installStickerPack(packId) {
    return this.post(`/api/sticker-packs/${packId}/install`, {});
  }

  /** #527: DELETE /api/users/me/sticker-packs/{packId} — убрать из профиля (пак остаётся). */
  uninstallStickerPack(packId) {
    return this.del(`/api/users/me/sticker-packs/${packId}`);
  }

  /** #527: DELETE /api/sticker-packs/{packId}/stickers/{stickerId}. */
  deleteSticker(packId, stickerId) {
    return this.del(`/api/sticker-packs/${packId}/stickers/${stickerId}`);
  }

  /**
   * #527: POST /api/sticker-packs/{packId}/stickers multipart: file (PNG/WebP/GIF) + для смайлика
   * name, emojis[] (повторяющееся поле), keywords[]. -> StickerResponse.
   */
  async addSticker(packId, file, { name, emojis, keywords } = {}) {
    const path = `/api/sticker-packs/${packId}/stickers`;
    const res = await this._fetch(path, () => {
      const form = new FormData();
      form.append('file', file);
      if (name) form.append('name', name.trim());
      (emojis || []).forEach((e) => form.append('emojis', e));
      (keywords || []).forEach((k) => form.append('keywords', k));
      const headers = {};
      if (this.accessToken) headers.Authorization = `Bearer ${this.accessToken}`;
      return { method: 'POST', headers, credentials: 'include', body: form };
    });
    if (!res.ok) throw await parseError(res, path);
    return res.json();
  }

  /** #464: GET /api/calls/ice-servers -> { iceServers: [{ urls[], username?, credential? }], ttlSeconds }. Пустой iceServers — TURN не настроен. */
  getIceServers() {
    return this.get('/api/calls/ice-servers');
  }

  /**
   * #465: звонки 1:1. CallResponse: { id, chatId, peerUserId, direction: IN|OUT, state: RINGING|ACTIVE|ENDED,
   * reason?, video, createdAt, answeredAt, endedAt, durationSec, peer? }. Ошибки: err_call_not_direct (400),
   * err_call_privacy (403), err_call_state / err_call_answered_elsewhere (409).
   * SSE-события: call.incoming, call.accepted, call.ended, call.signal (kind OFFER|ANSWER|ICE).
   */
  startCall(chatId, video = false) { return this.post('/api/calls', { chatId, video }); }
  acceptCall(id) { return this.post(`/api/calls/${id}/accept`); }
  declineCall(id) { return this.post(`/api/calls/${id}/decline`); }
  hangupCall(id, failed = false) { return this.post(`/api/calls/${id}/hangup`, failed ? { reason: 'FAILED' } : {}); }
  sendCallOffer(id, sdp) { return this.post(`/api/calls/${id}/offer`, { sdp }); }
  sendCallAnswer(id, sdp) { return this.post(`/api/calls/${id}/answer`, { sdp }); }
  sendCallIce(id, { candidate, sdpMid, sdpMLineIndex }) { return this.post(`/api/calls/${id}/ice`, { candidate, sdpMid, sdpMLineIndex }); }
  markCallVideo(id) { return this.post(`/api/calls/${id}/video`); }
  /** GET /api/calls?cursor&limit -> { items: CallResponse[] (с peer), nextCursor }. */
  getCallHistory(cursor, limit = 30) {
    const q = `limit=${limit}` + (cursor ? `&cursor=${encodeURIComponent(cursor)}` : '');
    return this.get(`/api/calls?${q}`);
  }
  /** GET /api/calls/active -> CallResponse | 204 (пусто). */
  getActiveCall() { return this.get('/api/calls/active'); }
  getCall(id) { return this.get(`/api/calls/${id}`); }
  /** GET/PUT /api/users/me/privacy/calls { mode: EVERYONE|CONTACTS|NOBODY }. */
  getCallsPrivacy() { return this.get('/api/users/me/privacy/calls'); }
  setCallsPrivacy(mode) { return this.put('/api/users/me/privacy/calls', { mode }); }

  /**
   * GET /api/attachments/{id}/content и .../link-preview/image нельзя открыть через <img>/<a>:
   * эндпоинты требуют Bearer, а теги заголовок не ставят.
   * Поэтому качаем blob с токеном (Blob для превью и скачивания делает UI).
   */
  async downloadAttachmentBlob(attachmentId) {
    const path = `/api/attachments/${attachmentId}/content`;
    const res = await this._fetch(path, () => ({
      method: 'GET',
      headers: this._headers(false),
      credentials: 'include',
    }));
    if (!res.ok) throw await parseError(res, path);
    return res.blob();
  }

  /** #631: GET /api/chats/{chatId}/messages/{messageId}/link-preview/image — картинка превью ссылки (Bearer), 404 — нет. */
  async downloadLinkPreviewImage(chatId, messageId) {
    const path = `/api/chats/${chatId}/messages/${messageId}/link-preview/image`;
    const res = await this._fetch(path, () => ({
      method: 'GET',
      headers: this._headers(false),
      credentials: 'include',
    }));
    if (!res.ok) throw await parseError(res, path);
    return res.blob();
  }

  // --- Расшифровка голосовых (#545; эндпоинты — #371) ---

  /**
   * POST /api/attachments/{id}/transcription — поставить голосовое в очередь расшифровки.
   * Возвращает { status, text } (PENDING|DONE|FAILED); готовность приходит по SSE
   * message.updated — App.jsx перечитывает сообщение, transcription приедет в AttachmentResponse.
   * Ошибки: 400 — сервис не настроен на сервере или SECRET-чат.
   */
  requestTranscription(attachmentId) {
    return this.post(`/api/attachments/${attachmentId}/transcription`);
  }

  /**
   * GET /api/features — возможности сервера: { transcription, bots } (расшифровка настроена,
   * TRANSCRIBE_API_URL). Кэшируется один раз на загрузку страницы; при недоступности
   * сервера/старом бэкенде — { transcription: false } (функция выключена, без ошибок в UI).
   */
  features() {
    if (!this._featuresPromise) {
      this._featuresPromise = this.get('/api/features').then(
        (f) => ({ transcription: !!f?.transcription, bots: !!f?.bots }),
        () => ({ transcription: false, bots: false }),
      );
    }
    return this._featuresPromise;
  }

  // --- Боты (#690) ---

  /** POST /api/chats/{chatId}/messages/{messageId}/callback { data } — нажатие inline-кнопки бота. */
  messageCallback(chatId, messageId, data) {
    return this.post(`/api/chats/${chatId}/messages/${messageId}/callback`, { data });
  }

  // --- Inline-режим ботов (#700) ---

  /** GET /api/inline/bot?username= -> { botId, username, displayName, placeholder }. */
  inlineBot(username) {
    return this.get(`/api/inline/bot?username=${encodeURIComponent(username)}`);
  }

  /** GET /api/inline?botUsername&q&offset&chatId -> { queryId, results, nextOffset, ... }. */
  inlineQuery({ botUsername, q = '', offset = '', chatId } = {}) {
    const p = new URLSearchParams({ botUsername, q, offset });
    if (chatId) p.set('chatId', chatId);
    return this.get(`/api/inline?${p.toString()}`);
  }

  /** POST /api/inline/send { queryId, resultId, chatId, topicId?, replyToMessageId? } -> сообщение. */
  inlineSend({ queryId, resultId, chatId, topicId, replyToMessageId }) {
    const body = { queryId, resultId, chatId };
    if (topicId) body.topicId = topicId;
    if (replyToMessageId) body.replyToMessageId = replyToMessageId;
    return this.post('/api/inline/send', body);
  }

  /** Путь превью результата (GET /api/inline/{queryId}/results/{resultId}/preview). */
  inlinePreviewUrl(queryId, resultId) {
    return `/api/inline/${encodeURIComponent(queryId)}/results/${encodeURIComponent(resultId)}/preview`;
  }

  /** Превью результата inline (требует Bearer) -> Blob. */
  async inlinePreviewBlob(queryId, resultId) {
    const path = this.inlinePreviewUrl(queryId, resultId);
    const res = await this._fetch(path, () => ({
      method: 'GET',
      headers: this._headers(false),
      credentials: 'include',
    }));
    if (!res.ok) throw await parseError(res, path);
    return res.blob();
  }

  // --- Версия приложения и настройки уведомлений (#697) ---

  /** POST /api/users/me/app-version { platform, version } -> 204. */
  reportAppVersion(platform, version) {
    return this.post('/api/users/me/app-version', { platform, version });
  }

  /** GET /api/users/me/notification-settings -> { releaseNotesOptOut }. */
  getNotificationSettings() {
    return this.get('/api/users/me/notification-settings');
  }

  /** PATCH /api/users/me/notification-settings { releaseNotesOptOut } -> { releaseNotesOptOut }. */
  patchNotificationSettings(body) {
    return this.patch('/api/users/me/notification-settings', body);
  }

  /** GET /api/chats/{chatId}/bot-commands — команды ботов чата. */
  botCommands(chatId) {
    return this.get(`/api/chats/${chatId}/bot-commands`);
  }
}

export const api = new ApiClient();

export function errorText(err) {
  if (!err) return 'Что-то пошло не так';
  if (err instanceof ApiError) {
    const details = (err.details || []).filter((d) => d && d !== err.message);
    return details.length ? `${err.message}: ${details.join('; ')}` : err.message;
  }
  return err.message || String(err);
}
