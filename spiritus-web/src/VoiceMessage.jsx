import { useState, useRef, useEffect } from 'react';
import { api, errorText } from './lib/api.js';
import { formatDuration, decodeWaveform } from './lib/voiceRecorder.js';
import { transcriptState, transcriptText, canRequestTranscription } from './lib/transcript.js';

/**
 * Компонент воспроизведения голосового сообщения (#542).
 *
 * Отображает кнопку play/pause, прогресс-бар и длительность.
 * Загружает аудио через API с Bearer-токеном.
 *
 * #545: расшифровка под плеером — кнопка «Показать текст»/«Скрыть текст» и текст
 * во всю ширину пузыря (вертикальный VoiceView, как на Android, #402). PENDING —
 * «Расшифровывается…», FAILED — «Не удалось расшифровать» с повтором, DONE без текста —
 * «Речь не распознана». Если расшифровки нет, а сервер её умеет (GET /api/features),
 * кнопка «Расшифровать» — POST /api/attachments/{id}/transcription; готовность приходит
 * по SSE message.updated (App.jsx перечитывает сообщение).
 */
export default function VoiceMessage({ attachment, compact = false, onError }) {
  const [isPlaying, setIsPlaying] = useState(false);
  const [currentTime, setCurrentTime] = useState(0);
  const [duration, setDuration] = useState(attachment.durationSec || 0);
  const [audioUrl, setAudioUrl] = useState(null);
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState(null);
  const audioRef = useRef(null);

  // #545: расшифровка
  const [showTranscript, setShowTranscript] = useState(false);
  const [transcriptionEnabled, setTranscriptionEnabled] = useState(false);
  const [requesting, setRequesting] = useState(false);
  const [requestedLocally, setRequestedLocally] = useState(false);

  // #545: настроена ли на сервере расшифровка (GET /api/features — кэш один на страницу)
  useEffect(() => {
    if (attachment.kind !== 'VOICE') return undefined;
    let cancelled = false;
    api.features().then((f) => {
      if (!cancelled) setTranscriptionEnabled(!!f.transcription);
    });
    return () => {
      cancelled = true;
    };
  }, [attachment.kind]);

  // #545: поставить голосовое в очередь расшифровки
  const requestTranscription = async () => {
    if (requesting) return;
    setRequesting(true);
    try {
      await api.requestTranscription(attachment.id);
      // До прихода message.updated (App.jsx перечитает сообщение) — показываем «Расшифровывается…»
      setRequestedLocally(true);
    } catch (err) {
      onError?.(errorText(err));
    } finally {
      setRequesting(false);
    }
  };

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

  // #545: состояние секции расшифровки
  const trState = transcriptState(attachment);
  // Сразу после постановки в очередь сервер ещё не прислал message.updated
  // (или подтяжка-message прошла раньше коммита) — показываем «Расшифровывается…»
  // до настоящего статуса.
  const state = trState === 'none' && requestedLocally ? 'pending' : trState;
  const canRequest = canRequestTranscription(attachment, transcriptionEnabled);
  const transcript = transcriptText(attachment);

  if (error) {
    return (
      <div className="voice-message error">
        <span className="voice-error">{error}</span>
      </div>
    );
  }

  return (
    <div className={`voice-message ${compact ? 'compact' : ''}`}>
      <div className="voice-player">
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

      {/* #545: расшифровка под плеером — текст во всю ширину пузыря */}
      {(state !== 'none' || canRequest) && (
        <div className="voice-transcript-section">
          {state === 'pending' && <div className="voice-transcript-note">Расшифровывается…</div>}
          {state === 'empty' && <div className="voice-transcript-note">Речь не распознана</div>}
          {state === 'failed' && <div className="voice-transcript-note">Не удалось расшифровать</div>}
          {canRequest && (state === 'none' || state === 'failed') && (
            <button
              type="button"
              className="voice-transcript-button"
              onClick={requestTranscription}
              disabled={requesting}
              title="Поставить голосовое в очередь расшифровки"
            >
              {requesting ? 'Расшифровывается…' : 'Расшифровать'}
            </button>
          )}
          {state === 'ready' && (
            <>
              <button
                type="button"
                className="voice-transcript-button"
                onClick={() => setShowTranscript((v) => !v)}
                aria-expanded={showTranscript}
              >
                {showTranscript ? 'Скрыть текст' : 'Показать текст'}
              </button>
              {showTranscript && transcript && <div className="voice-transcript">{transcript}</div>}
            </>
          )}
        </div>
      )}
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