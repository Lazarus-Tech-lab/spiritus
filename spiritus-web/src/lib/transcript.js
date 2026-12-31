// #545: расшифровка голосовых в плеере — чистая логика выбора состояния UI.
//
// Контракт бэкенда (AttachmentWebDtos.TranscriptionResponse, #371):
//   attachment.transcription = { status, text } | null | undefined
//   status: PENDING (в очереди) | DONE (готово, text — при успехе) | FAILED (сбой)
//   transcription == null — расшифровку не запрашивали (или вложение не голосовое).
//
// Готовность приходит по SSE message.updated (App.jsx перечитывает сообщение —
// AttachmentResponse приедет уже с transcription). UI-состояния секции под плеером:
//   none    — нет расшифровки; кнопка «Расшифровать» только если сервис включён (GET /api/features);
//   pending — «Расшифровывается…»;
//   ready   — есть текст: кнопка «Показать текст»/«Скрыть текст» + текст во всю ширину пузыря;
//   failed  — «Не удалось расшифровать» + повторный запрос;
//   empty   — DONE без текста: «Речь не распознана» (паритет с Android strings_transcribe).

export const TRANSCRIPTION_PENDING = 'PENDING';
export const TRANSCRIPTION_DONE = 'DONE';
export const TRANSCRIPTION_FAILED = 'FAILED';

/**
 * Состояние расшифровки вложения: 'none' | 'pending' | 'ready' | 'failed' | 'empty'.
 * @param {{ transcription?: { status?: string, text?: string } | null }} attachment
 */
export function transcriptState(attachment) {
  const tr = attachment?.transcription;
  if (!tr || !tr.status) return 'none';
  if (tr.status === TRANSCRIPTION_PENDING) return 'pending';
  if (tr.status === TRANSCRIPTION_FAILED) return 'failed';
  if (tr.status === TRANSCRIPTION_DONE) {
    return tr.text && tr.text.trim() ? 'ready' : 'empty';
  }
  return 'none';
}

/** Текст расшифровки (только при DONE с непустым текстом), иначе null. */
export function transcriptText(attachment) {
  const tr = attachment?.transcription;
  if (!tr || tr.status !== TRANSCRIPTION_DONE) return null;
  return tr.text && tr.text.trim() ? tr.text : null;
}

/**
 * Можно ли поставить вложение в очередь расшифровки (POST /api/attachments/{id}/transcription):
 * сервер умеет расшифровку (features.transcription), вложение — голосовое (VOICE),
 * расшифровки ещё нет ('none') или она завершилась сбоем ('failed' — повтор, как →A на Android).
 * @param {{ kind?: string, transcription?: object | null }} attachment
 * @param {boolean} transcriptionEnabled — GET /api/features → { transcription }
 */
export function canRequestTranscription(attachment, transcriptionEnabled) {
  if (!transcriptionEnabled) return false;
  if (!attachment || attachment.kind !== 'VOICE') return false;
  const state = transcriptState(attachment);
  return state === 'none' || state === 'failed';
}