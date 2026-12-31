package ru.spiritus.botapi;

import java.util.Map;

/** Ошибка Bot API: HTTP-статус = error_code, тело {ok:false,error_code,description[,parameters]}. */
public class BotApiException extends RuntimeException {
    private final int code;
    private final Map<String, Object> parameters;

    public BotApiException(int code, String description) {
        this(code, description, null);
    }

    public BotApiException(int code, String description, Map<String, Object> parameters) {
        super(description);
        this.code = code;
        this.parameters = parameters;
    }

    public int code() { return code; }

    public Map<String, Object> parameters() { return parameters; }

    public static BotApiException badRequest(String detail) {
        return new BotApiException(400, "Bad Request: " + detail);
    }
}
