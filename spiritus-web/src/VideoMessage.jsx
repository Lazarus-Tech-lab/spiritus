import { useEffect, useRef, useState } from 'react';
import { api } from './lib/api.js';
import { formatDuration } from './lib/videoRecorder.js';

/**
 * Компонент воспроизведения видеосообщения-«кружка» (#543).
 *
 * Круглый плеер (border-radius: 50%) с play/pause и длительностью —
 * паритет с Android (MediaViews.kt: round = kind == "VIDEO_MESSAGE").
 * Видео скачивается через API с Bearer-токеном (blob → objectURL),
 * как у голосовых (#542).
 */
export default function VideoMessage({ attachment, compact = false }) {
  const [isPlaying, setIsPlaying] = useState(false);
  const [duration, setDuration] = useState(attachment.durationSec || 0);
  const [videoUrl, setVideoUrl] = useState(null);
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState(null);
  const videoRef = useRef(null);

  // Загружаем видео при монтировании
  useEffect(() => {
    let objectUrl = null;
    let cancelled = false;

    const loadVideo = async () => {
      try {
        setLoading(true);
        setError(null);

        // Скачиваем blob через API (с Bearer-токеном)
        const blob = await api.downloadAttachmentBlob(attachment.id);
        if (cancelled) return;
        objectUrl = URL.createObjectURL(blob);
        setVideoUrl(objectUrl);
      } catch (err) {
        console.error('Failed to load video message:', err);
        if (!cancelled) setError('Ошибка загрузки');
      } finally {
        if (!cancelled) setLoading(false);
      }
    };

    loadVideo();

    // Cleanup при размонтировании
    return () => {
      cancelled = true;
      if (videoRef.current) {
        videoRef.current.pause();
        videoRef.current = null;
      }
      if (objectUrl) {
        URL.revokeObjectURL(objectUrl);
      }
    };
  }, [attachment.id]);

  const togglePlay = () => {
    const video = videoRef.current;
    if (!video) return;

    if (isPlaying) {
      video.pause();
      setIsPlaying(false);
    } else {
      video.play()
        .then(() => setIsPlaying(true))
        .catch((err) => {
          console.error('Playback error:', err);
          setError('Ошибка воспроизведения');
        });
    }
  };

  const handleKeyDown = (e) => {
    if (e.key === 'Enter' || e.key === ' ') {
      e.preventDefault();
      togglePlay();
    }
  };

  if (error) {
    return (
      <div className="video-message error">
        <span className="video-error">{error}</span>
      </div>
    );
  }

  return (
    <div
      className={`video-message ${compact ? 'compact' : ''} ${loading ? 'loading' : ''}`}
      role="button"
      tabIndex={0}
      aria-label={isPlaying ? 'Пауза' : 'Воспроизвести видеосообщение'}
      onClick={togglePlay}
      onKeyDown={handleKeyDown}
    >
      {videoUrl && (
        <video
          ref={videoRef}
          src={videoUrl}
          playsInline
          preload="metadata"
          onLoadedMetadata={(e) => {
            // Реальная длительность из видео, если она известна
            const d = e.currentTarget.duration;
            if (d && isFinite(d)) setDuration(Math.round(d));
          }}
          onEnded={() => {
            setIsPlaying(false);
            e.currentTarget.currentTime = 0;
          }}
        />
      )}

      {!isPlaying && (
        <div className="video-message-overlay">
          <span className="video-message-play">{loading ? '⋯' : '▶'}</span>
        </div>
      )}

      <span className="video-message-duration">{formatDuration(duration)}</span>
    </div>
  );
}