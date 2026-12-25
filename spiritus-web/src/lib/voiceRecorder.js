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

      const duration = Math.round((Date.now() - this.startTime) / 1000);

      this.mediaRecorder.onstop = () => {
        // Останавливаем анализ волны
        if (this.waveformInterval) {
          clearInterval(this.waveformInterval);
          this.waveformInterval = null;
        }

        // Закрываем AudioContext
        if (this.audioContext) {
          this.audioContext.close().catch(console.warn);
          this.audioContext = null;
        }

        // Останавливаем все дорожки микрофона
        if (this.stream) {
          this.stream.getTracks().forEach(track => track.stop());
          this.stream = null;
        }

        // Собираем blob
        const blob = new Blob(this.chunks, { 
          type: this.mediaRecorder.mimeType || 'audio/webm' 
        });

        // Ограничиваем waveform до 100 значений (лимит бэкенда)
        const limitedWaveform = this.waveform.slice(0, 100);

        resolve({
          blob,
          durationSec: duration,
          waveform: limitedWaveform
        });
      };

      this.mediaRecorder.onerror = (event) => {
        reject(new Error(`MediaRecorder error: ${event.error}`));
      };

      this.mediaRecorder.stop();
    });
  }

  /**
   * Отменяет запись без сохранения.
   */
  cancel() {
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

/**
 * Кодирует waveform массив в base64 строку для отправки на бэкенд.
 * @param {number[]} waveform - массив амплитуд (0-100)
 * @returns {string} base64 строка
 */
export function encodeWaveform(waveform) {
  if (!waveform || waveform.length === 0) {
    return null;
  }
  
  // Кодируем как JSON массив в base64
  const json = JSON.stringify(waveform);
  return btoa(json);
}

/**
 * Декодирует waveform из ответа API в массив амплитуд.
 * Бэкенд хранит waveform как строку: base64(JSON-массив чисел 0-100) (см. encodeWaveform).
 * @param {string|number[]|null} value
 * @returns {number[]|null}
 */
export function decodeWaveform(value) {
  if (!value) return null;
  if (Array.isArray(value)) return value;
  if (typeof value !== 'string') return null;
  try {
    const json = atob(value);
    const arr = JSON.parse(json);
    return Array.isArray(arr) ? arr : null;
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