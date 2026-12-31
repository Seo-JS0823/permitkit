package io.github.seojs0823.permitkit.spring.internal;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.time.Duration;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * {@link PeriodParser}에 대한 테스트.
 */
class PeriodParserTest {

    @Test
    @DisplayName("숫자와 단위를 기간으로 바꾼다")
    void parsesEveryUnit() {
        assertEquals(Duration.ofMillis(500), PeriodParser.parse("500ms"));
        assertEquals(Duration.ofSeconds(10), PeriodParser.parse("10s"));
        assertEquals(Duration.ofMinutes(1), PeriodParser.parse("1m"));
        assertEquals(Duration.ofHours(2), PeriodParser.parse("2h"));
        assertEquals(Duration.ofDays(1), PeriodParser.parse("1d"));
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "60", "m", "1분", "1 m", "-1m", "1M", "1m30s"})
    @DisplayName("형식이 맞지 않으면 IllegalArgumentException을 던진다")
    void rejectsInvalidFormat(String text) {
        assertThrows(IllegalArgumentException.class, () -> PeriodParser.parse(text));
    }
}