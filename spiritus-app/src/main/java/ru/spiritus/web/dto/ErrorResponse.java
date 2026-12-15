package ru.spiritus.web.dto;

import java.time.Instant;
import java.util.List;

/** dto_error_response: единый формат ошибок API (problem-details lite). */
public record ErrorResponse(
        String code,
        String message,
        List<String> details,
        Instant timestamp,
        String path) {}
