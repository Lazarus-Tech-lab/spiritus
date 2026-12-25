import { useState, useRef, useEffect } from 'react';
import { api } from './lib/api.js';
import { formatDuration, decodeWaveform } from './lib/voiceRecorder.js';

/**
 * Компонент воспроизведения голосового сообщения (#542).
 * 
 * Отображает кнопку play/pause, прогресс-бар и длительность.
 * Загружает аудио через API с Bearer-токеном.
 */
export default function VoiceMessage({ attachment, compact = false }) {
  const [isPlaying, setIsPlaying] = useState(false);
  const [currentTime, setCurrentTime] = useState(0);
  const [duration, setDuration] = useState(attachment.durationSec || 0);
  const [audioUrl, setAudioUrl] = useState(null);
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState(null);
  const audioRef = useRef(null);

  // Загружаем аудио при монтировании
  useEffect(() => {
    let objectUrl = null;
    
    const loadAudio = async () => {
      try {
        setLoading(true);
        setError(null);
        
        // Скачиваем blob через API (с Bearer-токеном)
        const blob = await api.downloadAttachmentBlob(attachment.id);
        objectUrl = URL.createObjectURL(blob);
        setAudioUrl(objectUrl);
        
        // Создаём audio элемент
        const audio = new Audio(objectUrl);
        audioRef.current = audio;
        
        audio.addEventListener('loadedmetadata', () => {
          // Используем реальную длительность из аудио, если она есть
          if (audio.duration && isFinite(audio.duration)) {
            setDuration(Math.round(audio.duration));
          }
        });
        
        audio.addEventListener('timeupdate', () => {
          setCurrentTime(audio.currentTime);
        });
        
        audio.addEventListener('ended', () => {
          setIsPlaying(false);
          setCurrentTime(0);
          audio.currentTime = 0;
        });
        
        audio.addEventListener('error', () => {
          setError('Не удалось загрузить аудио');
          setIsPlaying(false);
        });
        
      } catch (err) {
        console.error('Failed to load voice message:', err);
        setError('Ошибка загрузки');
      } finally {
        setLoading(false);
      }
    };

    loadAudio();

    // Cleanup при размонтировании
    return () => {
      if (audioRef.current) {
        audioRef.current.pause();
        audioRef.current = null;
      }
      if (objectUrl) {
        URL.revokeObjectURL(objectUrl);
      }
    };
  }, [attachment.id]);

  const togglePlay = () => {
    if (!audioRef.current) return;

    if (isPlaying) {
      audioRef.current.pause();
      setIsPlaying(false);
    } else {
      audioRef.current.play()
        .then(() => setIsPlaying(true))
        .catch(err => {
          console.error('Playback error:', err);
          setError('Ошибка воспроизведения');
        });
    }
  };

  const handleProgressClick = (e) => {
    if (!audioRef.current || !duration) return;
    
    const rect = e.currentTarget.getBoundingClientRect();
    const percent = (e.clientX - rect.left) / rect.width;
    const newTime = percent * duration;
    
    audioRef.current.currentTime = newTime;
    setCurrentTime(newTime);
  };

  const progress = duration > 0 ? (currentTime / duration) * 100 : 0;

  if (error) {
    return (
      <div className="voice-message error">
        <span className="voice-error">{error}</span>
      </div>
    );
  }

  return (
    <div className={`voice-message ${compact ? 'compact' : ''}`}>
      <button
        type="button"
        className="voice-play-button"
        onClick={togglePlay}
        disabled={loading || !audioUrl}
        title={isPlaying ? 'Пауза' : 'Воспроизвести'}
      >
        {loading ? (
          <span className="voice-loading">⋯</span>
        ) : isPlaying ? (
          <span className="voice-icon">⏸</span>
        ) : (
          <span className="voice-icon">▶</span>
        )}
      </button>

      <div className="voice-content">
        <div 
          className="voice-progress-container"
          onClick={handleProgressClick}
          title="Кликните для перемотки"
        >
          <div className="voice-progress-bar">
            <div 
              className="voice-progress-fill" 
              style={{ width: `${progress}%` }}
            />
          </div>
        </div>

        <div className="voice-meta">
          <span className="voice-duration">
            {formatDuration(isPlaying ? currentTime : duration)}
          </span>
          {attachment.sizeBytes && (
            <span className="voice-size">
              {formatBytes(attachment.sizeBytes)}
            </span>
          )}
        </div>
      </div>

      {/* Волновая форма (если есть waveform данные) */}
      {(() => {
        const wf = decodeWaveform(attachment.waveform);
        if (!wf || !wf.length || compact) return null;
        return (
          <div className="voice-waveform">
            {wf.map((amplitude, idx) => (
              <div
                key={idx}
                className="waveform-bar"
                style={{ height: `${Math.max(8, amplitude)}%` }}
              />
            ))}
          </div>
        );
      })()}
    </div>
  );
}

/**
 * Форматирует размер файла в человекочитаемый вид.
 */
function formatBytes(bytes) {
  if (!bytes) return '';
  if (bytes < 1024) return `${bytes} Б`;
  if (bytes < 1024 * 1024) return `${(bytes / 1024).toFixed(1)} КБ`;
  return `${(bytes / (1024 * 1024)).toFixed(1)} МБ`;
}