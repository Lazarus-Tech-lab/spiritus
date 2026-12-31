package ru.spiritus.application.service;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import ru.spiritus.application.port.out.BotRepository;
import ru.spiritus.domain.Bot;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.util.HexFormat;
import java.util.Optional;

/**
 * #694: токены ботов формата Telegram {@code <tg_num>:<35 символов [A-Za-z0-9_-]>}. В БД — только SHA-256 hex и
 * короткий префикс для показа владельцу. {@link #authenticate} понадобится Bot API (#695).
 */
@Service
public class BotTokenService {
    static final String ALPHABET = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789_-";
    static final int SECRET_LENGTH = 35;
    private static final int PREFIX_SECRET_CHARS = 4;

    private final BotRepository bots;
    private final SecureRandom random = new SecureRandom();

    public BotTokenService(BotRepository bots) {
        this.bots = bots;
    }

    /** Новый случайный токен для бота с числовым id {@code tgNum}. */
    public String generate(long tgNum) {
        StringBuilder sb = new StringBuilder().append(tgNum).append(':');
        for (int i = 0; i < SECRET_LENGTH; i++) sb.append(ALPHABET.charAt(random.nextInt(ALPHABET.length())));
        return sb.toString();
    }

    public static String hash(String token) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(token.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    /** Начало токена для показа: «123456:AbCd». */
    public static String prefixOf(String token) {
        int colon = token.indexOf(':');
        return token.substring(0, Math.min(token.length(), colon + 1 + PREFIX_SECRET_CHARS));
    }

    /** Выпускает новый токен боту и сохраняет (хеш + префикс). Возвращает открытый токен — единственный раз. */
    @Transactional
    public String issue(Bot bot, long tgNum) {
        String token = generate(tgNum);
        bot.rotateToken(hash(token), prefixOf(token));
        bots.save(bot);
        return token;
    }

    /** Бот по токену; отозванный/неизвестный — empty. */
    @Transactional(readOnly = true)
    public Optional<Bot> authenticate(String token) {
        if (token == null || token.isBlank()) return Optional.empty();
        return bots.findByTokenHash(hash(token.trim())).filter(b -> b.getRevokedAt() == null);
    }
}
