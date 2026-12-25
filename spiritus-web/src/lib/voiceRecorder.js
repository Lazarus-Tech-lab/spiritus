/**
 * Запись голосовых сообщений через MediaRecorder API (#542).
 * 
 * Формат: webm/opus (поддерживается всеми современными браузерами).
 * Бэкенд принимает через POST /api/attachments (multipart: file, kind=VOICE, durationSec, waveform).
 */

/**
 * Проверяет поддержку MediaRecorder и доступность микрофона.
 * @returns {Promise<boolean>} true если запись возможна
 */
export async function checkMicrophoneAccess() {
  if (!navigator.mediaDevices || !navigator.mediaDevices.getUserMedia) {
    return false;
  }
  
  try {
    const stream = await navigator.mediaDevices.getUserMedia({ audio: true });
    // Останавливаем все дорожки сразу - нам просто нужна проверка
    stream.getTracks().forEach(track => track.stop());
    return true;
  } catch (err) {
    console.error('Microphone access denied:', err);
    return false;
  }
}

/**
 * Класс для записи голосового сообщения.
 */
export class VoiceRecorder {
  constructor() {
    this.mediaRecorder = null;
    this.chunks = [];
    this.stream = null;
    this.startTime = null;
    this.audioContext = null;
    this.analyser = null;
    this.dataArray = null;
    this.waveformInterval = null;
    this.waveform = [];
  }

  /**
   * Начинает запись.
   * @returns {Promise<void>}
   */
  async start() {
    // Запрашиваем доступ к микрофону
    this.stream = await navigator.mediaDevices.getUserMedia({ 
      audio: {
        echoCancellation: true,
        noiseSuppression: true,
        autoGainControl: true
      } 
    });

    // Создаём MediaRecorder
    const options = {
      mimeType: 'audio/webm;codecs=opus',
      audioBitsPerSecond: 128000
    };

    // Проверяем поддержкуMimeType
    if (!MediaRecorder.isTypeSupported(options.mimeType)) {
      // Пробуем без codecs
      options.mimeType = 'audio/webm';
      if (!MediaRecorder.isTypeSupported(options.mimeType)) {
        // Fallback на формат по умолчанию
        this.mediaRecorder = new MediaRecorder(this.stream);
      } else {
        this.mediaRecorder = new MediaRecorder(this.stream, options);
      }
    } else {
      this.mediaRecorder = new MediaRecorder(this.stream, options);
    }

    this.chunks = [];
    this.waveform = [];
    this.startTime = Date.now();

    // Настраиваем WebAudio для анализа амплитуды (волна)
    try {
      this.audioContext = new (window.AudioContext || window.webkitAudioContext)();
      const source = this.audioContext.createMediaStreamSource(this.stream);
      this.analyser = this.audioContext.createAnalyser();
      this.analyser.fftSize = 256;
      this.dataArray = new Uint8Array(this.analyser.frequencyBinCount);
      source.connect(this.analyser);

      // Собираем амплитуды каждые 100мс для waveform
      this.waveformInterval = setInterval(() => {
        if (this.analyser && this.dataArray) {
          this.analyser.getByteFrequencyData(this.dataArray);
          // Берём среднюю амплитуду из первых бинов (низкие частоты - голос)
          let sum = 0;
          const binsToCheck = Math.min(20, this.dataArray.length);
          for (let i = 0; i < binsToCheck; i++) {
            sum += this.dataArray[i];
          }
          const avg = sum / binsToCheck;
          // Нормализуем в 0-100
          this.waveform.push(Math.min(100, Math.round((avg / 128) * 100)));
        }
      }, 100);
    } catch (err) {
      console.warn('WebAudio analysis failed, waveform will be empty:', err);
    }

    // Собираем чанки данных
    this.mediaRecorder.ondataavailable = (event) => {
      if (event.data.size > 0) {
        this.chunks.push(event.data);
      }
    };

    // Начинаем запись
    this.mediaRecorder.start(100); // Собираем чанки каждые 100мс
  }

  /**
   * Останавливает запись и возвращает blob с аудио.
   * @returns {Promise<{blob: Blob, durationSec: number, waveform: number[]}>}
   */
  async stop() {
    return new Promise((resolve, reject) => {
      if (!this.mediaRecorder) {
        reject(new Error('Recorder not initialized'));
        return;
      }

      // Бэкенд требует durationSec >= 1 (даже для Very коротких записей)
      const duration = Math.max(1, Math.round((Date.now() - this.startTime) / 1000));

      this.mediaRecorder.onstop = () => {
        this.releaseResources();

        // Собираем blob
        const blob = new Blob(this.chunks, { 
          type: this.mediaRecorder.mimeType || 'audio/webm' 
        });

        resolve({
          blob,
          durationSec: duration,
          waveform: this.waveform
        });
      };

      this.mediaRecorder.onerror = (event) => {
        // Освобождаем микрофон и AudioContext, иначе индикатор записи останется гореть
        this.releaseResources();
        reject(new Error(`MediaRecorder error: ${event.error}`));
      };

      this.mediaRecorder.stop();
    });
  }

  /**
   * Освобождает ресурсы записи: интервал анализа, AudioContext, дорожки микрофона.
   */
  releaseResources() {
    if (this.waveformInterval) {
      clearInterval(this.waveformInterval);
      this.waveformInterval = null;
    }

    if (this.audioContext) {
      this.audioContext.close().catch(console.warn);
      this.audioContext = null;
    }

    if (this.stream) {
      this.stream.getTracks().forEach(track => track.stop());
      this.stream = null;
    }
  }

  /**
   * Отменяет запись без сохранения.
   */
  cancel() {
    this.releaseResources();

    if (this.mediaRecorder && this.mediaRecorder.state !== 'inactive') {
      this.mediaRecorder.stop();
    }

    this.chunks = [];
    this.waveform = [];
  }

  /**
   * Возвращает текущее время записи в секундах.
   */
  getDuration() {
    if (!this.startTime) return 0;
    return Math.round((Date.now() - this.startTime) / 1000);
  }
}

/** Лимит бэкенда: waveform — base64 от ≤100 байт (AttachmentService). */
export const MAX_WAVEFORM_POINTS = 100;

/**
 * Сжимает ряд амплитуд (0-100) до ≤100 точек, беря максимум в каждом отрезке
 * (пики не теряются) — как WaveformCodec.resample на Android.
 * @param {number[]} levels
 * @param {number} points
 * @returns {number[]}
 */
function resamplePeaks(levels, points) {
  if (levels.length <= points) return levels;
  const out = new Array(points);
  for (let i = 0; i < points; i++) {
    const from = Math.floor((i * levels.length) / points);
    const to = Math.max(from + 1, Math.floor(((i + 1) * levels.length) / points));
    let m = 0;
    for (let j = from; j < to; j++) if (levels[j] > m) m = levels[j];
    out[i] = m;
  }
  return out;
}

/**
 * Кодирует waveform (амплитуды 0-100) в base64 СТРОГОГО формата бэкенда:
 * ≤100 сырых байт, 1 байт = 1 точка (0-255) — как WaveformCodec.encode на Android
 * (AttachmentService: «waveform — base64 от ≤100 байт громкости»).
 * @param {number[]} waveform - массив амплитуд (0-100)
 * @returns {string|null} base64 строка
 */
export function encodeWaveform(waveform) {
  if (!waveform || waveform.length === 0) {
    return null;
  }

  const points = resamplePeaks(waveform, MAX_WAVEFORM_POINTS);
  let bin = '';
  for (let i = 0; i < points.length; i++) {
    const v = Math.max(0, Math.min(100, points[i]));
    bin += String.fromCharCode(Math.round((v / 100) * 255));
  }
  return btoa(bin);
}

/**
 * Декодирует waveform из ответа API в массив амплитуд 0-100.
 * Формат бэкенда: base64 ≤100 сырых байт (байт/255*100) — совместимо с Android.
 * @param {string|number[]|null} value
 * @returns {number[]|null}
 */
export function decodeWaveform(value) {
  if (!value) return null;
  if (Array.isArray(value)) return value;
  if (typeof value !== 'string') return null;
  try {
    const bin = atob(value.trim());
    if (!bin.length) return null;
    const out = new Array(bin.length);
    for (let i = 0; i < bin.length; i++) {
      out[i] = Math.round((bin.charCodeAt(i) / 255) * 100);
    }
    return out;
  } catch {
    try {
      // На случай если пришёл plain JSON-массив.
      const arr = JSON.parse(value);
      return Array.isArray(arr) ? arr : null;
    } catch {
      return null;
    }
  }
}

/**
 * Форматирует длительность в MM:SS формат.
 * @param {number} seconds - длительность в секундах
 * @returns {string} отформатированная строка
 */
export function formatDuration(seconds) {
  if (!seconds || seconds < 0) return '0:00';
  
  const mins = Math.floor(seconds / 60);
  const secs = seconds % 60;
  return `${mins}:${secs.toString().padStart(2, '0')}`;
}