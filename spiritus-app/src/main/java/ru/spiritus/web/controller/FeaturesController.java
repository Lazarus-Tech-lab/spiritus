package ru.spiritus.web.controller;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;
import ru.spiritus.application.service.TranscriptionService;

/** #371: что умеет этот сервер (клиенты показывают функции по флагам). */
@RestController
@Tag(name = "Features")
public class FeaturesController {
    private final TranscriptionService transcription;

    public FeaturesController(TranscriptionService transcription) { this.transcription = transcription; }

    public record FeaturesResponse(boolean transcription, boolean bots) {}

    @GetMapping("/api/features")
    @Operation(summary = "Возможности сервера: transcription — расшифровка голосовых настроена (TRANSCRIBE_API_URL); bots — сервер знает ботов (#690)")
    public FeaturesResponse features() { return new FeaturesResponse(transcription.enabled(), true); }
}
