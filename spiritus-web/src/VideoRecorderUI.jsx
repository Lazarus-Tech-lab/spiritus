import { useEffect, useRef, useState } from 'react';
import {
  VideoRecorder,
  cameraErrorText,
  clampDurationSec,
  formatDuration,
  MAX_VIDEO_MESSAGE_SEC,
} from './lib/videoRecorder.js';
import Icon from './Icon.jsx';

/**
 * Компонент записи видеосообщения-«кружка» (#543).
 *
 * Кнопка камеры в поле ввода (запрашивает разрешение в момент нажатия),
 * круглый предпросмотр с потока камеры, таймер с лимитом 180с
 * (как у бэкенда: Attachment.java durationSec <= 180),
 * кнопки паузы, отмены и отправки.
 */
export default function VideoRecorderUI({ onSend, onCancel, disabled = false }) {
  const [isRecording, setIsRecording] = useState(false);
  const [isPaused, setIsPaused] = useState(false);
  const [duration, setDuration] = useState(0);
  const [error, setError] = useState(null);
  const [isPreparing, setIsPreparing] = useState(false);

  const recorderRef = useRef(null);
  const timerRef = useRef(null);
  const previewRef = useRef(null);
  const stoppingRef = useRef(false);

  // Таймер: обновляем длительность, авто-стоп на лимите 180с
  useEffect(() => {
    if (!isRecording) return undefined;
    timerRef.current = setInterval(() => {
      const recorder = recorderRef.current;
      if (!recorder) return;
      const d = recorder.getDuration();
      setDuration(d);
      if (d >= MAX_VIDEO_MESSAGE_SEC) {
        stopRecording();
      }
    }, 100);

    return () => {
      if (timerRef.current) {
        clearInterval(timerRef.current);
        timerRef.current = null;
      }
    };
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [isRecording]);

  // Привязываем поток камеры к круглому предпросмотру
  useEffect(() => {
    if (isRecording && previewRef.current && recorderRef.current) {
      previewRef.current.srcObject = recorderRef.current.getStream();
    }
  }, [isRecording]);

  // Cleanup при размонтировании
  useEffect(() => {
    return () => {
      if (recorderRef.current) {
        recorderRef.current.cancel();
        recorderRef.current = null;
      }
    };
  }, []);

  const startRecording = async () => {
    setError(null);
    setIsPreparing(true);

    try {
      const recorder = new VideoRecorder();
      await recorder.start();
      recorderRef.current = recorder;
      stoppingRef.current = false;

      setIsRecording(true);
      setIsPaused(false);
      setDuration(0);
    } catch (err) {
      console.error('Failed to start video recording:', err);
      // Отказ в разрешении / нет камеры — понятное сообщение (критерий #543)
      setError(cameraErrorText(err));
      recorderRef.current = null;
    } finally {
      setIsPreparing(false);
    }
  };

  const stopRecording = async () => {
    const recorder = recorderRef.current;
    if (!recorder || stoppingRef.current) return;
    stoppingRef.current = true;

    try {
      const result = await recorder.stop();
      // Длительность в диапазоне бэкенда 1-180с (на всякий случай)
      onSend?.({ ...result, durationSec: clampDurationSec(result.durationSec) });
    } catch (err) {
      console.error('Failed to stop video recording:', err);
      setError('Ошибка при завершении записи');
    } finally {
      recorderRef.current = null;
      stoppingRef.current = false;
      setIsRecording(false);
      setIsPaused(false);
      setDuration(0);
    }
  };

  const togglePause = () => {
    const recorder = recorderRef.current;
    if (!recorder) return;
    if (isPaused) {
      if (recorder.resume()) setIsPaused(false);
    } else if (recorder.pause()) {
      setIsPaused(true);
    }
  };

  const cancelRecording = () => {
    if (recorderRef.current) {
      recorderRef.current.cancel();
      recorderRef.current = null;
    }
    stoppingRef.current = false;

    setIsRecording(false);
    setIsPaused(false);
    setDuration(0);
    setError(null);

    if (onCancel) {
      onCancel();
    }
  };

  if (isRecording) {
    return (
      <div className="video-recorder recording">
        <video ref={previewRef} className="video-preview" muted playsInline autoPlay />

        <div className="recording-indicator">
          <span className="recording-dot" />
          <span className="recording-time">
            {formatDuration(duration)} / {formatDuration(MAX_VIDEO_MESSAGE_SEC)}
          </span>
        </div>

        <div className="recording-controls">
          <button
            type="button"
            className="video-cancel-button"
            onClick={cancelRecording}
            title="Отменить запись"
          >
            ✕
          </button>
          <button
            type="button"
            className="video-pause-button"
            onClick={togglePause}
            title={isPaused ? 'Продолжить запись' : 'Пауза'}
          >
            {isPaused ? '▶' : '⏸'}
          </button>
          <button
            type="button"
            className="video-send-button"
            onClick={stopRecording}
            title="Отправить видеосообщение"
          >
            ➤
          </button>
        </div>
      </div>
    );
  }

  return (
    <div className="video-recorder">
      {error && (
        <div className="video-recorder-error">
          {error}
        </div>
      )}

      <button
        type="button"
        className="video-record-button"
        onClick={startRecording}
        disabled={disabled || isPreparing}
        title="Записать видеосообщение (кружок)"
      >
        {isPreparing ? (
          <span className="video-preparing">⋯</span>
        ) : (
          <Icon name="videocam" size={20} />
        )}
      </button>
    </div>
  );
}