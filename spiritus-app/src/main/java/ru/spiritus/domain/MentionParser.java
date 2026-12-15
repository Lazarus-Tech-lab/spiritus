package ru.spiritus.domain;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Разбор упоминаний {@code @ник} из открытого текста сообщения (#25). Чистая логика без Spring/JPA:
 * сервис резолвит токены в пользователей и проверяет участие в чате.
 *
 * Правила (совпадают с Android MentionLogic): «@» не должен предшествовать символ ника
 * (иначе это e-mail и т.п.), ник — максимальная последовательность {@code [A-Za-z0-9_]}:
 * «@bobx» — это ник bobx, а не bob. Токены возвращаются в нижнем регистре, без повторов, в порядке появления.
 */
public final class MentionParser {
    private static final Pattern MENTION = Pattern.compile("(?<![A-Za-z0-9_])@([A-Za-z0-9_]+)");

    private MentionParser() {}

    /** Все токены упоминаний (lowercase username без «@»),distinct, в порядке появления. */
    public static List<String> extractTokens(String body) {
        if (body == null || body.isEmpty()) {
            return List.of();
        }
        LinkedHashSet<String> tokens = new LinkedHashSet<>();
        Matcher m = MENTION.matcher(body);
        while (m.find()) {
            tokens.add(m.group(1).toLowerCase(Locale.ROOT));
        }
        return new ArrayList<>(tokens);
    }
}
