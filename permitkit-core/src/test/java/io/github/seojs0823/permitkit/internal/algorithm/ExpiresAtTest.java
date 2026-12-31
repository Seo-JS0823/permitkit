package io.github.seojs0823.permitkit.internal.algorithm;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.time.Duration;
import java.time.Instant;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import io.github.seojs0823.permitkit.Limit;

/**
 * 모든 알고리즘이 {@link Algorithm#expiresAt}의 규칙을 지키는지 검증한다.
 *
 * <p>만료 시각이 이르면 한도를 초과하고, 늦으면 메모리를 낭비하므로 경계의 양쪽을 모두
 * 확인한다.
 */
class ExpiresAtTest {

    private static final Instant START = Instant.parse("2026-01-01T00:00:00Z");
    private static final Duration ONE_MINUTE = Duration.ofMinutes(1);

    @Test
    @DisplayName("고정 윈도우")
    void fixedWindow() {
        assertForgettable(new FixedWindow(Limit.fixedWindow(1, ONE_MINUTE)));
    }

    @Test
    @DisplayName("토큰 버킷")
    void tokenBucket() {
        assertForgettable(new TokenBucket(Limit.tokenBucket(1, ONE_MINUTE)));
    }

    @Test
    @DisplayName("슬라이딩 윈도우 로그")
    void slidingWindowLog() {
        assertForgettable(new SlidingWindowLog(Limit.slidingWindowLog(1, ONE_MINUTE)));
    }

    @Test
    @DisplayName("리키 버킷")
    void leakyBucket() {
        assertForgettable(new LeakyBucket(Limit.leakyBucket(1, ONE_MINUTE)));
    }

    /**
     * 만료 시각부터는 초기 상태와 판정이 같고, 그 직전까지는 다른지 확인한다.
     */
    private static <S> void assertForgettable(Algorithm<S> algorithm) {
        S used = algorithm.decide(algorithm.initialState(START), START).nextState();
        Instant expiresAt = algorithm.expiresAt(used);
        Instant justBefore = expiresAt.minusNanos(1);

        assertEquals(
                algorithm.decide(algorithm.initialState(expiresAt), expiresAt),
                algorithm.decide(used, expiresAt));
        assertNotEquals(
                algorithm.decide(algorithm.initialState(justBefore), justBefore),
                algorithm.decide(used, justBefore));
        assertThrows(NullPointerException.class, () -> algorithm.expiresAt(null));
    }
}