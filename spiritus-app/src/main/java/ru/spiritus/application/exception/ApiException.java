package ru.spiritus.application.exception;

import java.util.List;

/** Ошибки API: коды и HTTP-статусы строго по компонентам err_* из схемы. */
public class ApiException extends RuntimeException {
    private final int httpStatus;
    private final String code;
    private final List<String> details;

    private ApiException(int httpStatus, String code, String message, List<String> details) {
        super(message);
        this.httpStatus = httpStatus;
        this.code = code;
        this.details = details == null ? List.of() : List.copyOf(details);
    }

    public static ApiException validation(String message) {
        return new ApiException(400, "err_validation", message, List.of(message));
    }
    public static ApiException validation(String message, List<String> details) {
        return new ApiException(400, "err_validation", message, details);
    }
    public static ApiException unauthorized(String message) {
        return new ApiException(401, "err_unauthorized", message, List.of());
    }
    public static ApiException forbidden(String message) {
        return new ApiException(403, "err_forbidden", message, List.of());
    }
    public static ApiException notFound(String what) {
        return new ApiException(404, "err_not_found", what + " not found", List.of());
    }
    /** #254: закреплено уже [max] чатов — новый не закрепить (409, код для клиентов). */
    public static ApiException pinLimit(int max) {
        return new ApiException(409, "err_pin_limit", "pinned chats limit reached: " + max, List.of(String.valueOf(max)));
    }

    /** #704: неверный текущий пароль при смене (400, не 401 — клиенты на 401 делают refresh/выход). */
    public static ApiException wrongPassword() {
        return new ApiException(400, "err_wrong_password", "current password is incorrect", List.of());
    }

    public static ApiException conflict(String message) {
        return new ApiException(409, "err_conflict", message, List.of());
    }
    /** #465: ошибка с прикладным кодом (err_call_*) для клиентов. */
    public static ApiException coded(int httpStatus, String code, String message) {
        return new ApiException(httpStatus, code, message, List.of());
    }
    /** #30: ссылка-приглашение истекла, отозвана или исчерпана. */
    public static ApiException gone(String message) {
        return new ApiException(410, "err_gone", message, List.of());
    }
    /** #715: превышен лимит частоты запросов. */
    public static ApiException tooManyRequests() {
        return new ApiException(429, "err_rate_limited", "rate limit exceeded", List.of());
    }
    public static ApiException payloadTooLarge(String message) {
        return new ApiException(413, "err_payload_too_large", message, List.of());
    }

    public int getHttpStatus() { return httpStatus; }
    public String getCode() { return code; }
    public List<String> getDetails() { return details; }
}
