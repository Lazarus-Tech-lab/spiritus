package ru.spiritus.domain;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** #25: разбор @ник — границы токена, e-mail не упоминание, регистр и повторы. */
class MentionParserTest {

    @Test
    void extractsTokensLowercasedDistinctInOrder() {
        assertEquals(List.of("bob", "alice_1"), MentionParser.extractTokens("привет @Bob и @ALICE_1, снова @bob"));
    }

    @Test
    void emailIsNotAMention() {
        assertEquals(List.of(), MentionParser.extractTokens("пиши на bob@example.com"));
        assertEquals(List.of("carol"), MentionParser.extractTokens("bob@example.com и @carol"));
    }

    @Test
    void tokenIsMaximal() {
        // @bobx — ник bobx целиком, а не bob с хвостом.
        assertEquals(List.of("bobx"), MentionParser.extractTokens("@bobx привет"));
        assertEquals(List.of("bob"), MentionParser.extractTokens("@bob, привет! (@BOB)"));
    }

    @Test
    void atSignAloneAndNullBody() {
        assertEquals(List.of(), MentionParser.extractTokens("@ @@ @ "));
        assertEquals(List.of(), MentionParser.extractTokens(null));
        assertEquals(List.of(), MentionParser.extractTokens(""));
        assertEquals(List.of(), MentionParser.extractTokens("просто текст без собаки"));
    }

    @Test
    void punctuationBeforeAtIsAllowed() {
        assertEquals(List.of("bob"), MentionParser.extractTokens("(@bob): смотри"));
        assertEquals(List.of("bob"), MentionParser.extractTokens("—@bob"));
    }
}
