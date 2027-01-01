package io.github.seojs0823.permitkit.internal;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTimeoutPreemptively;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Duration;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Supplier;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import io.github.seojs0823.permitkit.Limit;
import io.github.seojs0823.permitkit.RateLimitPolicy;
import io.github.seojs0823.permitkit.RateLimitResult;
import io.github.seojs0823.permitkit.RateLimitResult.Outcome;
import io.github.seojs0823.permitkit.RateLimitStore;
import io.github.seojs0823.permitkit.RateLimiters;

/**
 * {@link StoreCallLimiter}에 대한 테스트. 대답하지 않는 저장소를 흉내 내어 검증한다.
 */
class StoreCallLimiterTest {

    private static final Duration SHORT = Duration.ofMillis(50);
    private static final Duration LONG = Duration.ofSeconds(5);
    // 제한이 동작하지 않으면 테스트가 끝나지 않으므로 이 시간이 지나면 실패로 끝낸다.
    private static final Duration GIVE_UP = Duration.ofSeconds(2);

    private final CountDownLatch recovered = new CountDownLatch(1);

    @AfterEach
    void recover() {
        recovered.countDown();
    }

    @Test
    @DisplayName("제때 끝나면 결과를 그대로 돌려준다")
    void returnsResult() {
        assertEquals("ok", new StoreCallLimiter(LONG, 1).call(() -> "ok"));
    }

    @Test
    @DisplayName("저장소의 예외를 그대로 전달한다")
    void keepsException() {
        RuntimeException failure = new StoreFailureException("failed to read state");

        assertSame(failure, assertThrows(StoreFailureException.class,
                () -> new StoreCallLimiter(LONG, 1).call(() -> {
                    throw failure;
                })));
    }

    @Test
    @DisplayName("제한 시간 안에 대답이 없으면 기다리지 않고 알린다")
    void stopsWaitingAfterTimeout() {
        StoreCallLimiter limiter = new StoreCallLimiter(SHORT, 1);

        assertTimeoutPreemptively(GIVE_UP, () -> assertThrows(
                StoreFailureException.class, () -> limiter.call(this::hang)));
    }

    @Test
    @DisplayName("끝나지 않은 호출이 상한만큼 쌓이면 저장소를 부르지 않는다")
    void rejectsWhenFull() {
        StoreCallLimiter limiter = new StoreCallLimiter(SHORT, 1);
        AtomicInteger calls = new AtomicInteger();

        assertTimeoutPreemptively(GIVE_UP, () -> {
            // 기다리기를 그만뒀을 뿐, 저장소를 부른 쪽은 아직 끝나지 않았다.
            assertThrows(StoreFailureException.class, () -> limiter.call(this::hang));
            assertThrows(StoreFailureException.class,
                    () -> limiter.call(calls::incrementAndGet));
        });
        assertEquals(0, calls.get());
    }

    @Test
    @DisplayName("호출이 끝나면 성공이든 실패든 자리를 돌려준다")
    void releasesAfterCall() throws InterruptedException {
        StoreCallLimiter limiter = new StoreCallLimiter(LONG, 1);

        for (int i = 0; i < 3; i++) {
            assertEquals("ok", callWhenFree(limiter, () -> "ok"));
            assertThrows(IllegalStateException.class, () -> callWhenFree(limiter, () -> {
                throw new IllegalStateException("connection refused");
            }));
        }
    }

    @Test
    @DisplayName("기다리다 인터럽트되면 바로 끝내고 인터럽트 상태를 남긴다")
    void keepsInterruptStatus() {
        StoreCallLimiter limiter = new StoreCallLimiter(LONG, 1);

        Thread.currentThread().interrupt();
        try {
            assertThrows(StoreFailureException.class, () -> limiter.call(this::hang));
        } finally {
            // 다음 테스트에 영향을 주지 않도록 인터럽트 상태를 확인하면서 지운다.
            assertTrue(Thread.interrupted());
        }
    }

    @Test
    @DisplayName("저장소가 멈춰도 요청은 저장소 장애로 빨리 끝난다")
    void limitsStoreOfRateLimiters() {
        RateLimiters limiters = RateLimiters.builder()
                .policy(RateLimitPolicy.of("login", Limit.fixedWindow(1, Duration.ofMinutes(1))))
                .store(new HangingStore())
                .storeTimeout(SHORT)
                .build();

        RateLimitResult result = assertTimeoutPreemptively(GIVE_UP,
                () -> limiters.get("login").tryAcquire("userA"));

        assertFalse(result.isAllowed());
        assertEquals(Outcome.STORE_FAILURE, result.outcome());
    }

    @Test
    @DisplayName("0 이하의 제한 시간과 상한은 거부한다")
    void rejectsInvalidInput() {
        assertThrows(IllegalArgumentException.class,
                () -> new StoreCallLimiter(Duration.ZERO, 1));
        assertThrows(IllegalArgumentException.class, () -> new StoreCallLimiter(SHORT, 0));
        assertThrows(IllegalArgumentException.class,
                () -> RateLimiters.builder().storeTimeout(Duration.ZERO));
        assertThrows(IllegalArgumentException.class,
            () -> RateLimiters.builder().maxInFlight(0));
    }
    
    @Test
    @DisplayName("모든 정책이 maxInFlight에 적은 상한 하나를 함께 쓴다")
    void sharesMaxInFlight() {
        RateLimiters limiters = RateLimiters.builder()
                .policy(RateLimitPolicy.of("login", Limit.fixedWindow(1, Duration.ofMinutes(1))))
                .policy(RateLimitPolicy.of("search", Limit.fixedWindow(1, Duration.ofMinutes(1))))
                .store(new HangingStore())
                .storeTimeout(SHORT)
                .maxInFlight(1)
                .build();

        assertTimeoutPreemptively(GIVE_UP, () -> {
            // 하나뿐인 자리를 login이 차지한 채 끝나지 않는다.
            limiters.get("login").tryAcquire("userA");
            RateLimitResult result = limiters.get("search").tryAcquire("userA");

            assertEquals("too many store calls in flight",
                    result.failureCause().orElseThrow().getMessage());
        });
    }
    
    @Test
    @DisplayName("기다리기를 그만두어도 저장소의 일이 끝날 때까지 자리를 지킨다")
    void keepsSlotUntilStoreFinishes() {
        StoreCallLimiter limiter = new StoreCallLimiter(SHORT, 1);

        assertTimeoutPreemptively(GIVE_UP, () -> {
            assertThrows(StoreFailureException.class, () -> limiter.call(this::waitForStore));
            assertThrows(StoreFailureException.class, () -> callWhenFree(limiter, () -> "ok"));
        });
    }
    
    @Test
    @DisplayName("기다리다 인터럽트되어도 저장소의 일이 끝날 때까지 자리를 지킨다")
    void keepsSlotAfterInterrupt() {
        StoreCallLimiter limiter = new StoreCallLimiter(LONG, 1);
        Thread caller = Thread.currentThread();

        try {
            assertThrows(StoreFailureException.class, () -> limiter.call(() -> {
                // 저장소의 일이 시작된 뒤에 호출한 스레드를 인터럽트한다.
                caller.interrupt();
                return waitForStore();
            }));
        } finally {
            // 아래의 확인과 다음 테스트에 영향을 주지 않도록 지운다.
            assertTrue(Thread.interrupted());
        }

        assertThrows(StoreFailureException.class, () -> callWhenFree(limiter, () -> "ok"));
    }

    /**
     * 앞의 호출이 자리를 돌려줄 때까지 잠깐 기다렸다가 부른다.
     */
    private static <T> T callWhenFree(StoreCallLimiter limiter, Supplier<T> action)
            throws InterruptedException {
        Thread.sleep(20);
        return limiter.call(action);
    }

    /**
     * 인터럽트도 무시하고, 테스트가 끝날 때까지 대답하지 않는다.
     */
    private String hang() {
        while (true) {
            try {
                recovered.await();
                return "late";
            } catch (InterruptedException e) {
                // 인터럽트에 반응하지 않는 저장소를 흉내 낸다.
            }
        }
    }
    
    /**
     * Redis 클라이언트처럼, 인터럽트되면 보낸 명령을 남겨 둔 채 바로 돌아온다.
     */
    private String waitForStore() {
        try {
            recovered.await();
            return "late";
        } catch (InterruptedException e) {
            throw new IllegalStateException("interrupted", e);
        }
    }

    /**
     * 모든 연산이 대답하지 않는 저장소.
     */
    private final class HangingStore implements RateLimitStore {

        @Override
        public Snapshot read(String key) {
            hang();
            return new Snapshot(null, null);
        }

        @Override
        public boolean compareAndSet(
                String key, byte[] expected, byte[] next, Duration timeToLive) {
            hang();
            return false;
        }
    }
}