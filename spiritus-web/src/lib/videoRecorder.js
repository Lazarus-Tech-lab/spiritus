/**
 * Запись видеосообщений-«кружков» через MediaRecorder API (#543).
 *
 * Формат: video/webm (vp9/vp8) с fallback на video/mp4 — бэкенд принимает
 * webm/mp4 через POST /api/attachments (kind=VIDEO_MESSAGE, durationSec 1-180).
 * waveform не собираем: бэкенд принимает его только для VOICE (Attachment.setWaveform).
 *
 * Чистые функции (clampDurationSec, pickVideoMimeType, cameraErrorText, …)
 * вынесены отдельно и покрыты тестами (videoRecorder.test.js).
 */

/** Лимит длительности VIDEO_MESSAGE на бэкенде (Attachment.java: durationSec <= 180). */
export const MAX_VIDEO_MESSAGE_SEC = 180;

/** MIME-типы записи по приоритету: сначала webm, потом mp4 (Safari). */
export const VIDEO_MIME_CANDIDATES = [
  'video/webm;codecs=vp9',
  'video/webm;codecs=vp8',
  'video/webm',
  'video/mp4',
];

/**
 * Подбирает поддерживаемый браузером MIME-тип записи.
 * @param {(type: string) => boolean} [isSupported] проверка поддержки (inj. для тестов)
 * @returns {string|null} первый поддерживаемый тип или null (MediaRecorder выберет сам)
 */
export function pickVideoMimeType(isSupported) {
  const check = isSupported || ((type) => {
    try {
      return typeof MediaRecorder !== 'undefined' && MediaRecorder.isTypeSupported(type);
    } catch {
      return false;
    }
  });
  for (const type of VIDEO_MIME_CANDIDATES) {
    if (check(type)) return type;
  }
  return null;
}

/**
 * Приводит длительность к диапазону бэкенда 1-180 секунд
 * (как coerceIn(1, 180) на Android, ChatScreen.kt).
 * @param {number} value
 * @returns {number} целые секунды в [1, MAX_VIDEO_MESSAGE_SEC]
 */
export function clampDurationSec(value) {
  const n = Math.round(Number(value));
  if (!Number.isFinite(n)) return 1;
  return Math.min(MAX_VIDEO_MESSAGE_SEC, Math.max(1, n));
}

/** Расширение файла под MIME-тип записи (по умолчанию webm). */
export function videoExtensionFor(mimeType) {
  return String(mimeType || '').includes('mp4') ? 'mp4' : 'webm';
}

/** Имя файла видеосообщения: video_<timestamp>.<ext>. */
export function videoMessageFileName(mimeType, timestamp = Date.now()) {
  return `video_${timestamp}.${videoExtensionFor(mimeType)}`;
}

/**
 * Понятный текст ошибки камеры (критерий приёмки #543: отказ в разрешении /
 * нет камеры — понятное сообщение). Чистая функция — покрыта тестами.
 * @param {{ name?: string }} err
 * @returns {string}
 */
export function cameraErrorText(err) {
  const name = err && err.name;
  if (name === 'NotAllowedError' || name === 'PermissionDeniedError') {
    return 'Доступ к камере запрещён. Разрешите доступ в настройках браузера.';
  }
  if (name === 'NotFoundError' || name === 'DevicesNotFoundError') {
    return 'Камера не найдена. Подключите камеру и попробуйте снова.';
  }
  if (name === 'NotReadableError' || name === 'TrackStartError') {
    return 'Камера занята другим приложением. Закройте его и попробуйте снова.';
  }
  if (name === 'OverconstrainedError') {
    return 'Камера не поддерживает выбранный режим. Попробуйте снова.';
  }
  return 'Не удалось начать запись видео. Проверьте настройки камеры.';
}

/**
 * Класс записи видеосообщения: камера (фронтальная по умолчанию) + микрофон,
 * круглый предпросмотр отдаёт через getStream(), лимит 180с контролирует UI
 * по getDuration(). Пауза/продолжение — с корректным учётом времени в паузе.
 */
export class VideoRecorder {
  constructor({ facingMode = 'user' } = {}) {
    this.facingMode = facingMode;
    this.mediaRecorder = null;
    this.chunks = [];
    this.stream = null;
    this.startTime = null;
    this.pausedTime = 0;    // суммарное время в паузах, мс
    this.pauseStart = null; // момент начала текущей паузы (null — не на паузе)
    this.isPaused = false;
  }

  /**
   * Начинает запись (запрашивает камеру и микрофон — разрешение в момент
   * использования, по нажатию кнопки камеры).
   * @returns {Promise<void>}
   */
  async start() {
    try {
      this.stream = await navigator.mediaDevices.getUserMedia({
        video: { facingMode: this.facingMode },
        audio: { echoCancellation: true, noiseSuppression: true },
      });

      const mimeType = pickVideoMimeType();
      this.mediaRecorder = mimeType
        ? new MediaRecorder(this.stream, { mimeType })
        : new MediaRecorder(this.stream);

      this.chunks = [];
      this.startTime = Date.now();
      this.pausedTime = 0;
      this.pauseStart = null;
      this.isPaused = false;

      this.mediaRecorder.ondataavailable = (event) => {
        if (event.data.size > 0) this.chunks.push(event.data);
      };

      this.mediaRecorder.start(250); // чанки каждые 250мс
    } catch (err) {
      // Не оставляем дорожки камеры/микрофона включёнными при отказе
      this.releaseResources();
      throw err;
    }
  }

  /** Медиапоток для круглого предпросмотра в VideoRecorderUI. */
  getStream() {
    return this.stream;
  }

  /** Длительность записи в секундах (без времени в паузах). */
  getDuration() {
    if (!this.startTime) return 0;
    const paused = this.pausedTime + (this.pauseStart !== null ? Date.now() - this.pauseStart : 0);
    return Math.max(0, Math.round((Date.now() - this.startTime - paused) / 1000));
  }

  /**
   * Ставит запись на паузу.
   * @returns {boolean} true если пауза случилась (старый MediaRecorder может её не поддерживать)
   */
  pause() {
    if (!this.mediaRecorder || this.mediaRecorder.state !== 'recording' || this.isPaused) return false;
    try {
      this.mediaRecorder.pause();
    } catch (err) {
      console.warn('MediaRecorder pause not supported:', err);
      return false;
    }
    this.pauseStart = Date.now();
    this.isPaused = true;
    return true;
  }

  /**
   * Продолжает запись после паузы.
   * @returns {boolean} true если запись возобновилась
   */
  resume() {
    if (!this.mediaRecorder || !this.isPaused) return false;
    try {
      this.mediaRecorder.resume();
    } catch (err) {
      console.warn('MediaRecorder resume not supported:', err);
      return false;
    }
    if (this.pauseStart !== null) this.pausedTime += Date.now() - this.pauseStart;
    this.pauseStart = null;
    this.isPaused = false;
    return true;
  }

  /**
   * Останавливает запись и возвращает blob с видео.
   * @returns {Promise<{blob: Blob, durationSec: number, mimeType: string|null}>}
   */
  async stop() {
    return new Promise((resolve, reject) => {
      if (!this.mediaRecorder) {
        reject(new Error('Видеорекордер не инициализирован'));
        return;
      }

      // Бэкенд требует durationSec в диапазоне 1-180 (Attachment.java)
      const durationSec = clampDurationSec(this.getDuration());

      this.mediaRecorder.onstop = () => {
        this.releaseResources();
        const blob = new Blob(this.chunks, {
          type: this.mediaRecorder.mimeType || 'video/webm',
        });
        resolve({ blob, durationSec, mimeType: this.mediaRecorder.mimeType || null });
      };

      this.mediaRecorder.onerror = (event) => {
        // Освобождаем камеру/микрофон, иначе предпросмотр останется включённым
        this.releaseResources();
        reject(new Error(`MediaRecorder error: ${event.error}`));
      };

      if (this.mediaRecorder.state === 'inactive') {
        // Уже остановлен (например, после onerror) — промис уже отклонён
        this.releaseResources();
        reject(new Error('MediaRecorder уже остановлен'));
        return;
      }

      this.mediaRecorder.stop();
    });
  }

  /** Освобождает ресурсы записи: дорожки камеры и микрофона. */
  releaseResources() {
    if (this.stream) {
      this.stream.getTracks().forEach((track) => track.stop());
      this.stream = null;
    }
    this.pauseStart = null;
    this.isPaused = false;
  }

  /** Отменяет запись без сохранения. */
  cancel() {
    if (this.mediaRecorder && this.mediaRecorder.state !== 'inactive') {
      this.mediaRecorder.stop();
    }
    this.releaseResources();
    this.chunks = [];
  }
}

// Переиспользуем форматтер длительности MM:SS из модуля голосовых (#542)
export { formatDuration } from './voiceRecorder.js';