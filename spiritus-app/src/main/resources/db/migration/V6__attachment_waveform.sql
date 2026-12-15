-- 1.2.0: форма волны голосовых (base64 от <=100 байт громкости), рисуется в пузыре как в Telegram.
ALTER TABLE attachments ADD COLUMN waveform VARCHAR(255);
