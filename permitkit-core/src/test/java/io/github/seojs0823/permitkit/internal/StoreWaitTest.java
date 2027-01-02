package io.github.seojs0823.permitkit.internal;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Duration;
import java.time.Instant;
import java.time.InstantSource;
import java.util.concurrent.atomic.AtomicInteger;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import io.github.seojs0823.permitkit.Limit;
import io.github.seojs0823.permitkit.OnStoreFailure;
import io.github.seojs0823.permitkit.RateLimitPolicy;
import io.github.seojs0823.permitkit.RateLimitResult;
import io.github.seojs0823.permitkit.RateLimitResult.Outcome;
import io.github.seojs0823.permitkit.RateLimitStore;
import io.github.seojs0823.permitkit.RateLimiter;
import io.github.seojs0823.permitkit.RateLimiters;

/**
 * 저장소를 쓰면서 기다리는 요청이 최대 대기 시간과 인터럽트를 지키는지 검증한다.
 *
 * <p>장애 시 허용하도록 정해, 장애로 잘못 판단하면 요청이 통과하게 만든다.
 */
class StoreWaitTest {

    private static final Duration MAX_WAIT = Duration.ofMillis(300);

    private final SlowStore store = new SlowStore();
    private final RateLimiter limiter = RateLimiters.builder()
            .policy(RateLimitPolicy.of("wait", Limit.tokenBucket(1, Duration.ofMillis(200))))
            .store(store)
            .storeTimeout(Duration.ofSeconds(5))
            .onStoreFailure(OnStoreFailure.ALLOW)
            .build()
            .get("wait");

    @Test
    @DisplayName("저장소의 대답을 기다리다 인터럽트되면 InterruptedException을 던진다")
    void throwsWhenInterruptedDuringStoreCall() {
        store.slowFrom = 1;

        Thread.currentThread().interrupt();

        assertThrows(InterruptedException.class, () -> limiter.tryAcquire("userA", MAX_WAIT));
        assertFalse(Thread.interrupted());
    }

    @Test
    @DisplayName("기다린 뒤 저장소가 느리면 최대 대기 시간에 맞춰 거부한다")
    void rejectsWhenWaitExpiresDuringStoreCall() throws InterruptedException {
        limiter.tryAcquire("userA");
        store.slowFrom = 3; // 1번은 위의 요청, 2번은 거부된 판정, 3번은 깨어난 뒤의 판정이다.

        long startedAt = System.nanoTime();
        RateLimitResult result = limiter.tryAcquire("userA", MAX_WAIT);
        Duration elapsed = Duration.ofNanos(System.nanoTime() - startedAt);

        assertEquals(Outcome.REJECTED, result.outcome());
        assertEquals(3, store.reads);
        // 고치기 전에는 저장소가 대답하는 2초 뒤에야 끝난다.
        assertTrue(elapsed.compareTo(Duration.ofSeconds(1)) < 0, elapsed::toString);
    }

    @Test
    @DisplayName("기다린 뒤 저장소에 장애가 나면 거부가 아니라 저장소 장애로 알린다")
    void reportsFailureAfterWaiting() throws InterruptedException {
        limiter.tryAcquire("userA");
        store.failFrom = 3;

        RateLimitResult result = limiter.tryAcquire("userA", MAX_WAIT);

        assertEquals(Outcome.STORE_FAILURE, result.outcome());
    }
    
    @Test
    @DisplayName("최대 대기 시간이 딱 끝날 때 깨어나도 저장소에 한 번은 다녀온다")
    void callsStoreOnceMoreAtDeadline() throws InterruptedException {
        AtomicInteger readings = new AtomicInteger();
        // 시작할 때와 거부된 뒤에는 0초, 깨어난 뒤에는 최대 대기 시간이 딱 끝난 시각이다.
        InstantSource clock = () -> readings.incrementAndGet() <= 2
                ? Instant.EPOCH
                : Instant.EPOCH.plus(MAX_WAIT);
        RateLimiter limiter = RateLimiters.builder()
                .policy(RateLimitPolicy.of("deadline", Limit.tokenBucket(1, Duration.ofMillis(200))))
                .store(store)
                .clock(clock)
                .build()
                .get("deadline");
        limiter.tryAcquire("userA");

        RateLimitResult result = limiter.tryAcquire("userA", MAX_WAIT);

        assertEquals(Outcome.ALLOWED, result.outcome());
        assertEquals(3, store.reads);
    }

    /**
     * 정해진 번째 읽기부터 2초씩 걸리거나 실패하는 저장소.
     */
    private static final class SlowStore implements RateLimitStore {

        private final RateLimitStore delegate = new MapRateLimitStore(InstantSource.system());
        private volatile int slowFrom = Integer.MAX_VALUE;
        private volatile int failFrom = Integer.MAX_VALUE;
        private volatile int reads;

        @Override
        public Snapshot read(String key) {
            reads++;
            if (reads >= failFrom) {
                throw new IllegalStateException("connection refused");
            }
            if (reads >= slowFrom) {
                try {
                    Thread.sleep(2_000);
                } catch (InterruptedException e) {
                    throw new IllegalStateException(e);
                }
            }
            return delegate.read(key);
        }

        @Override
        public boolean compareAndSet(
                String key, byte[] expected, byte[] next, Duration timeToLive) {
            return delegate.compareAndSet(key, expected, next, timeToLive);
        }
    }
}