package io.github.seojs0823.permitkit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Duration;
import java.time.Instant;
import java.time.InstantSource;
import java.util.List;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * 공개 API만으로 정책을 등록하고 판정하는 전체 흐름을 검증한다.
 *
 * <p>사용자의 코드와 같은 조건이 되도록 {@code internal} 패키지를 사용하지 않는다.
 */
class RateLimitersTest {

    private static final InstantSource CLOCK =
            InstantSource.fixed(Instant.parse("2026-01-01T00:00:00Z"));
    private static final Limit ONE_PER_MINUTE =
            Limit.fixedWindow(1, Duration.ofMinutes(1));

    private final RateLimiters limiters = RateLimiters.builder()
            .policy(RateLimitPolicy.of("post", ONE_PER_MINUTE))
            .policy(RateLimitPolicy.of("search",
                    Limit.tokenBucket(10, Duration.ofSeconds(1)),
                    Limit.fixedWindow(2, Duration.ofDays(1))))
            .clock(CLOCK)
            .build();

    @Test
    @DisplayName("정책마다 한도를 따로 센다")
    void countsPerPolicy() {
        assertTrue(limiters.get("post").tryAcquire("userA").isAllowed());
        assertFalse(limiters.get("post").tryAcquire("userA").isAllowed());

        // post를 다 써도 search에는 영향이 없다. search는 하루 2번까지다.
        assertTrue(limiters.get("search").tryAcquire("userA").isAllowed());
        assertTrue(limiters.get("search").tryAcquire("userA").isAllowed());
        assertFalse(limiters.get("search").tryAcquire("userA").isAllowed());
    }

    @Test
    @DisplayName("같은 이름은 항상 같은 객체를 돌려준다")
    void returnsSameInstance() {
        assertSame(limiters.get("post"), limiters.get("post"));
    }

    @Test
    @DisplayName("등록하지 않은 이름은 이름을 알려 주며 거부한다")
    void rejectsUnknownName() {
        // post를 psot로 잘못 쓴 상황
        IllegalArgumentException e = assertThrows(IllegalArgumentException.class,
                () -> limiters.get("psot"));

        assertTrue(e.getMessage().contains("psot"));
    }

    @Test
    @DisplayName("같은 이름의 정책을 두 번 등록할 수 없다")
    void rejectsDuplicateName() {
        RateLimiters.Builder builder = RateLimiters.builder()
                .policy(RateLimitPolicy.of("post", ONE_PER_MINUTE));
        RateLimitPolicy duplicate = RateLimitPolicy.of("post",
                Limit.fixedWindow(100, Duration.ofMinutes(1)));

        assertThrows(IllegalArgumentException.class, () -> builder.policy(duplicate));
    }

    @Test
    @DisplayName("정책은 이름과 한도를 가진 값 객체다")
    void policyIsValueObject() {
        assertEquals(
                RateLimitPolicy.of("post", ONE_PER_MINUTE),
                new RateLimitPolicy("post", List.of(ONE_PER_MINUTE)));
    }

    @Test
    @DisplayName("null과 빈 값은 거부한다")
    void rejectsInvalidInput() {
        assertThrows(NullPointerException.class, () -> limiters.get(null));
        assertThrows(NullPointerException.class, () -> RateLimiters.builder().policy(null));
        assertThrows(NullPointerException.class, () -> RateLimiters.builder().clock(null));
        assertThrows(IllegalArgumentException.class, () -> RateLimiters.builder().keyPrefix(" "));
        assertThrows(NullPointerException.class, () -> RateLimitPolicy.of(null, ONE_PER_MINUTE));
        assertThrows(NullPointerException.class, () -> RateLimitPolicy.of("post", (Limit) null));
        assertThrows(IllegalArgumentException.class, () -> RateLimitPolicy.of(" ", ONE_PER_MINUTE));
        assertThrows(IllegalArgumentException.class, () -> RateLimitPolicy.of("post"));
    }
}