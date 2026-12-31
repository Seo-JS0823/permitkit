package io.github.seojs0823.permitkit.internal;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.time.Duration;
import java.time.Instant;
import java.time.InstantSource;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.function.Executable;

import io.github.seojs0823.permitkit.Limit;
import io.github.seojs0823.permitkit.internal.algorithm.AlgorithmFactory;
import io.github.seojs0823.permitkit.internal.algorithm.Decision;
import io.github.seojs0823.permitkit.internal.algorithm.FixedWindow;
import io.github.seojs0823.permitkit.internal.algorithm.FixedWindowState;
import io.github.seojs0823.permitkit.internal.algorithm.TokenBucket;
import io.github.seojs0823.permitkit.internal.algorithm.TokenBucketState;

/**
 * {@code null}을 받는 즉시 거부하고, 예외 메시지로 잘못된 값의 이름을 알려 주는지 검증한다.
 *
 * <p>늦게 발견하면 원인과 먼 곳에서 예외가 발생하므로 메시지까지 확인한다.
 */
class NullSafetyTest {

    private static final Instant NOW = Instant.parse("2026-01-01T00:00:00Z");
    private static final Duration ONE_MINUTE = Duration.ofMinutes(1);

    private final FixedWindow fixedWindow =
            new FixedWindow(Limit.fixedWindow(1, ONE_MINUTE));
    private final TokenBucket tokenBucket =
            new TokenBucket(Limit.tokenBucket(1, ONE_MINUTE));

    @Test
    @DisplayName("상태와 결과는 null을 담지 않는다")
    void recordsRejectNull() {
        assertNullRejected("nextState", () -> Decision.allow(null));
        assertNullRejected("retryAfter", () -> Decision.reject("state", null));
        assertNullRejected("windowStart", () -> new FixedWindowState(null, 0));
        assertNullRejected("refilledAt", () -> new TokenBucketState(1, null));
    }

    @Test
    @DisplayName("알고리즘은 null을 받자마자 거부한다")
    void algorithmsRejectNull() {
        assertNullRejected("now", () -> fixedWindow.initialState(null));
        assertNullRejected("current", () -> fixedWindow.decide(null, NOW));
        assertNullRejected("now", () -> fixedWindow.decide(fixedWindow.initialState(NOW), null));
        assertNullRejected("now", () -> tokenBucket.initialState(null));
        assertNullRejected("current", () -> tokenBucket.decide(null, NOW));
        assertNullRejected("now", () -> tokenBucket.decide(tokenBucket.initialState(NOW), null));
    }

    @Test
    @DisplayName("팩토리와 실행기도 null을 거부한다")
    void entryPointsRejectNull() {
        MemoryExecutor<FixedWindowState> executor =
                new MemoryExecutor<>(fixedWindow, InstantSource.fixed(NOW));

        assertNullRejected("limit", () -> AlgorithmFactory.create(null));
        assertNullRejected("key", () -> executor.execute(null));
    }

    /**
     * {@link NullPointerException}이 발생하고 메시지가 {@code name}과 같은지 확인한다.
     */
    private static void assertNullRejected(String name, Executable code) {
        NullPointerException e = assertThrows(NullPointerException.class, code);
        assertEquals(name, e.getMessage());
    }
}