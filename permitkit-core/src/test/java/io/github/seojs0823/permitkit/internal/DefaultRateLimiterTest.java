package io.github.seojs0823.permitkit.internal;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Duration;
import java.time.Instant;
import java.time.InstantSource;
import java.util.List;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import io.github.seojs0823.permitkit.Limit;
import io.github.seojs0823.permitkit.RateLimitResult;
import io.github.seojs0823.permitkit.RateLimitResult.Outcome;
import io.github.seojs0823.permitkit.RateLimiter;

/**
 * {@link DefaultRateLimiter}가 기다리지 않는 요청을 {@link RateLimiter}의 규칙대로
 * 처리하는지 검증한다.
 */
class DefaultRateLimiterTest {

    private static final Duration ONE_MINUTE = Duration.ofMinutes(1);
    private static final InstantSource CLOCK =
            InstantSource.fixed(Instant.parse("2026-01-01T00:00:00Z"));

    private final RateLimiter limiter =
            new DefaultRateLimiter(Limit.fixedWindow(1, ONE_MINUTE), CLOCK);

    @Test
    @DisplayName("한도 안이면 허용하고, 넘으면 남은 시간과 함께 거부한다")
    void allowsThenRejects() {
        RateLimitResult first = limiter.tryAcquire("userA");
        RateLimitResult second = limiter.tryAcquire("userA");

        assertTrue(first.isAllowed());
        assertEquals(Outcome.ALLOWED, first.outcome());
        assertEquals(Duration.ZERO, first.retryAfter());

        assertFalse(second.isAllowed());
        assertEquals(Outcome.REJECTED, second.outcome());
        assertEquals(ONE_MINUTE, second.retryAfter());
    }

    @Test
    @DisplayName("키 없는 요청은 한도 하나를 함께 쓰고, 키가 있는 요청과 섞이지 않는다")
    void sharesOneLimitWithoutKey() {
        assertTrue(limiter.tryAcquire().isAllowed());
        assertFalse(limiter.tryAcquire().isAllowed());
        assertTrue(limiter.tryAcquire("userA").isAllowed());
    }

    @Test
    @DisplayName("네 알고리즘을 모두 같은 방법으로 쓴다")
    void worksWithEveryAlgorithm() {
        List<Limit> limits = List.of(
                Limit.fixedWindow(1, ONE_MINUTE),
                Limit.tokenBucket(1, ONE_MINUTE),
                Limit.slidingWindowLog(1, ONE_MINUTE),
                Limit.leakyBucket(1, ONE_MINUTE));

        for (Limit limit : limits) {
            RateLimiter each = new DefaultRateLimiter(limit, CLOCK);

            // 실패했을 때 어떤 알고리즘인지 알 수 있도록 메시지에 종류를 남긴다.
            assertTrue(each.tryAcquire("userA").isAllowed(), limit.type().name());
            assertFalse(each.tryAcquire("userA").isAllowed(), limit.type().name());
        }
    }

    @Test
    @DisplayName("null과 빈 키는 거부한다")
    void rejectsInvalidInput() {
        Limit limit = Limit.fixedWindow(1, ONE_MINUTE);

        assertThrows(NullPointerException.class, () -> new DefaultRateLimiter(null, CLOCK));
        assertThrows(NullPointerException.class, () -> new DefaultRateLimiter(limit, null));
        assertThrows(NullPointerException.class, () -> limiter.tryAcquire((String) null));
        assertThrows(IllegalArgumentException.class, () -> limiter.tryAcquire(""));
        assertThrows(NullPointerException.class, () -> RateLimitResult.rejected(null));
    }
}