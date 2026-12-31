import { useState, useRef, useEffect } from 'react';
import { VoiceRecorder, formatDuration } from './lib/voiceRecorder.js';
import Icon from './Icon.jsx';

/**
 * Компонент записи голосового сообщения (#542).
 * 
 * Кнопка микрофона, таймер записи, кнопки отмены и отправки.
 */
export default function VoiceRecorderUI({ onSend, onCancel, disabled = false }) {
  const [isRecording, setIsRecording] = useState(false);
  const [duration, setDuration] = useState(0);
  const [error, setError] = useState(null);
  const [isPreparing, setIsPreparing] = useState(false);
  
  const recorderRef = useRef(null);
  const timerIntervalRef = useRef(null);

  // Обновляем таймер во время записи
  useEffect(() => {
    if (isRecording) {
      timerIntervalRef.current = setInterval(() => {
        if (recorderRef.current) {
          setDuration(recorderRef.current.getDuration());
        }
      }, 100);
    } else {
      if (timerIntervalRef.current) {
        clearInterval(timerIntervalRef.current);
        timerIntervalRef.current = null;
      }
    }

    return () => {
      if (timerIntervalRef.current) {
        clearInterval(timerIntervalRef.current);
      }
    };
  }, [isRecording]);

  // Cleanup при размонтировании
  useEffect(() => {
    return () => {
      if (recorderRef.current) {
        recorderRef.current.cancel();
      }
    };
  }, []);

  const startRecording = async () => {
    setError(null);
    setIsPreparing(true);

    try {
      recorderRef.current = new VoiceRecorder();
      await recorderRef.current.start();
      
      setIsRecording(true);
      setDuration(0);
    } catch (err) {
      console.error('Failed to start recording:', err);
      
      if (err.name === 'NotAllowedError') {
        setError('Доступ к микрофону запрещён. Разрешите доступ в настройках браузера.');
      } else if (err.name === 'NotFoundError') {
        setError('Микрофон не найден. Подключите микрофон и попробуйте снова.');
      } else {
        setError('Не удалось начать запись. Проверьте настройки микрофона.');
      }
      
      recorderRef.current = null;
    } finally {
      setIsPreparing(false);
    }
  };

  const stopRecording = async () => {
    if (!recorderRef.current) return;

    try {
      const result = await recorderRef.current.stop();
      
      setIsRecording(false);
      setDuration(0);
      
      // Отправляем результат наверх
      if (onSend) {
        onSend(result);
      }
    } catch (err) {
      console.error('Failed to stop recording:', err);
      setError('Ошибка при завершении записи');
    } finally {
      recorderRef.current = null;
    }
  };

  const cancelRecording = () => {
    if (recorderRef.current) {
      recorderRef.current.cancel();
      recorderRef.current = null;
    }
    
    setIsRecording(false);
    setDuration(0);
    setError(null);
    
    if (onCancel) {
      onCancel();
    }
  };

  if (isRecording) {
    return (
      <div className="voice-recorder recording">
        <div className="recording-indicator">
          <span className="recording-dot" />
          <span className="recording-time">{formatDuration(duration)}</span>
        </div>

        <div className="recording-controls">
          <button
            type="button"
            className="voice-cancel-button"
            onClick={cancelRecording}
            title="Отменить запись"
          >
            ✕
          </button>

          <button
            type="button"
            className="voice-send-button"
            onClick={stopRecording}
            title="Отправить голосовое"
          >
            ▶
          </button>
        </div>
      </div>
    );
  }

  return (
    <div className="voice-recorder">
      {error && (
        <div className="voice-recorder-error">
          {error}
        </div>
      )}

      <button
        type="button"
        className="voice-record-button"
        onClick={startRecording}
        disabled={disabled || isPreparing}
        title="Записать голосовое сообщение"
      >
        {isPreparing ? (
          <span className="voice-preparing">⋯</span>
        ) : (
          <Icon name="mic" size={20} />
        )}
      </button>
    </div>
  );
}