package io.github.seojs0823.permitkit.internal;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Duration;
import java.time.Instant;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import io.github.seojs0823.permitkit.Limit;
import io.github.seojs0823.permitkit.RateLimitResult;
import io.github.seojs0823.permitkit.RateLimiter;
import io.github.seojs0823.permitkit.internal.algorithm.CompositeAlgorithm;
import io.github.seojs0823.permitkit.internal.algorithm.CompositeState;
import io.github.seojs0823.permitkit.internal.algorithm.Decision;
import io.github.seojs0823.permitkit.internal.algorithm.FixedWindow;

/**
 * 여러 한도를 함께 적용할 때의 판정을 검증한다.
 *
 * <p>일부 한도만 차감되는 문제는 여러 요청이 이어질 때 드러나므로, 주로
 * {@link DefaultRateLimiter}를 통해 실제 사용 흐름으로 확인한다.
 */
class CompositeAlgorithmTest {

    private final FakeTime time = new FakeTime();

    @Test
    @DisplayName("하나라도 거부하면 다른 한도도 쓰지 않는다")
    void usesNothingWhenRejected() {
        // 1초에 1번이면서 하루에 3번
        RateLimiter limiter = DefaultRateLimiter.withLimits(List.of(
                Limit.fixedWindow(3, Duration.ofDays(1)),
                Limit.fixedWindow(1, Duration.ofSeconds(1))), time);

        assertTrue(limiter.tryAcquire("userA").isAllowed());
        // 1초 한도에 걸려 10번 거부된다. 하루 한도는 줄어들면 안 된다.
        for (int i = 0; i < 10; i++) {
            assertFalse(limiter.tryAcquire("userA").isAllowed());
        }

        time.sleep(Duration.ofSeconds(1));
        assertTrue(limiter.tryAcquire("userA").isAllowed());
        time.sleep(Duration.ofSeconds(1));
        assertTrue(limiter.tryAcquire("userA").isAllowed());

        // 하루 3번을 모두 썼다. 이제 1초가 지나도 거부한다.
        time.sleep(Duration.ofSeconds(1));
        assertFalse(limiter.tryAcquire("userA").isAllowed());
    }

    @Test
    @DisplayName("여러 한도가 거부하면 가장 긴 대기 시간을 알려 준다")
    void returnsLongestWait() {
        // 첫 번째나 마지막 값을 고르는 잘못된 구현을 잡기 위해 가장 긴 것을 가운데에 둔다.
        RateLimiter limiter = DefaultRateLimiter.withLimits(List.of(
                Limit.fixedWindow(1, Duration.ofSeconds(1)),
                Limit.fixedWindow(1, Duration.ofMinutes(1)),
                Limit.fixedWindow(1, Duration.ofSeconds(10))), time);
        limiter.tryAcquire("userA");

        RateLimitResult result = limiter.tryAcquire("userA");

        assertFalse(result.isAllowed());
        assertEquals(Duration.ofMinutes(1), result.retryAfter());
    }

    @Test
    @DisplayName("서로 다른 알고리즘을 섞고 동시에 요청해도 한도를 지킨다")
    void neverExceedsUnderConcurrency() throws InterruptedException {
        RateLimiter limiter = DefaultRateLimiter.withLimits(List.of(
                Limit.tokenBucket(1_000, Duration.ofMinutes(1)),
                Limit.slidingWindowLog(100, Duration.ofMinutes(1))), time);
        AtomicInteger allowed = new AtomicInteger();
        CountDownLatch start = new CountDownLatch(1);

        try (ExecutorService pool = Executors.newFixedThreadPool(16)) {
            for (int i = 0; i < 16; i++) {
                pool.submit(() -> {
                    start.await();
                    for (int j = 0; j < 200; j++) {
                        if (limiter.tryAcquire("userA").isAllowed()) {
                            allowed.incrementAndGet();
                        }
                    }
                    return null;
                });
            }
            start.countDown();
        }

        // 3,200번 요청했지만 더 작은 한도인 100번만 허용된다.
        assertEquals(100, allowed.get());
    }

    @Test
    @DisplayName("가장 늦은 만료 시각에 만료된다")
    void expiresAtLatest() {
        CompositeAlgorithm algorithm = new CompositeAlgorithm(List.of(
                new FixedWindow(Limit.fixedWindow(1, Duration.ofMinutes(1))),
                new FixedWindow(Limit.fixedWindow(1, Duration.ofSeconds(1)))));
        Instant now = time.instant();

        assertEquals(now.plus(Duration.ofMinutes(1)),
                algorithm.expiresAt(algorithm.initialState(now)));
    }

    @Test
    @DisplayName("null과 빈 목록은 거부한다")
    void rejectsInvalidInput() {
        List<Limit> containsNull = Arrays.asList((Limit) null);

        assertThrows(NullPointerException.class,
                () -> DefaultRateLimiter.withLimits(null, time));
        assertThrows(NullPointerException.class,
                () -> DefaultRateLimiter.withLimits(containsNull, time));
        assertThrows(IllegalArgumentException.class,
                () -> DefaultRateLimiter.withLimits(List.of(), time));
        assertThrows(NullPointerException.class, () -> new CompositeState(null));
    }
    
    @Test
    @DisplayName("거부하면 받은 상태를 그대로 돌려준다")
    void keepsStateWhenRejected() {
        CompositeAlgorithm algorithm = new CompositeAlgorithm(List.of(
                new FixedWindow(Limit.fixedWindow(3, Duration.ofDays(1))),
                new FixedWindow(Limit.fixedWindow(1, Duration.ofSeconds(1)))));
        Instant now = time.instant();
        CompositeState used = algorithm.decide(algorithm.initialState(now), now).nextState();

        Decision<CompositeState> rejected = algorithm.decide(used, now);

        assertFalse(rejected.allowed());
        assertEquals(used, rejected.nextState());
    }
}