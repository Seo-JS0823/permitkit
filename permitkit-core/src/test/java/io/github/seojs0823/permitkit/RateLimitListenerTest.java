package io.github.seojs0823.permitkit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import io.github.seojs0823.permitkit.RateLimitResult.Outcome;

/**
 * {@link RateLimitListener}에 대한 테스트.
 */
class RateLimitListenerTest {

    private record Event(String policyName, Outcome outcome, Duration waited) {
    }

    private static final Limit ONE_PER_MINUTE = Limit.fixedWindow(1, Duration.ofMinutes(1));

    private final List<Event> events = new ArrayList<>();
    private final RateLimitListener recorder =
            (policyName, result, waited) -> events.add(new Event(policyName, result.outcome(), waited));

    @Test
    @DisplayName("허용과 거부를 정책 이름과 함께 알린다")
    void reportsAllowedAndRejected() {
        RateLimiter limiter = builder(ONE_PER_MINUTE).listener(recorder).build().get("post");

        limiter.tryAcquire("userA");
        limiter.tryAcquire("userA");

        assertEquals(List.of(
                new Event("post", Outcome.ALLOWED, Duration.ZERO),
                new Event("post", Outcome.REJECTED, Duration.ZERO)), events);
    }

    @Test
    @DisplayName("기다린 요청은 마지막 결과를 한 번만 알린다")
    void reportsWaitedRequestOnce() throws InterruptedException {
        Limit limit = Limit.leakyBucket(1, Duration.ofMillis(200));
        RateLimiter limiter = builder(limit).listener(recorder).build().get("post");
        limiter.tryAcquire("userA");
        events.clear();

        limiter.tryAcquire("userA", Duration.ofSeconds(5));

        assertEquals(1, events.size());
        assertEquals(Outcome.ALLOWED, events.get(0).outcome());
        assertTrue(events.get(0).waited().isPositive());
    }

    @Test
    @DisplayName("장애로 허용한 요청도 저장소 장애로 알린다")
    void reportsStoreFailure() {
        RateLimiter limiter = builder(ONE_PER_MINUTE)
                .store(new BrokenStore())
                .onStoreFailure(OnStoreFailure.ALLOW)
                .listener(recorder)
                .build()
                .get("post");

        assertTrue(limiter.tryAcquire("userA").isAllowed());

        assertEquals(List.of(new Event("post", Outcome.STORE_FAILURE, Duration.ZERO)), events);
    }

    @Test
    @DisplayName("리스너가 예외를 던져도 판정과 다음 리스너는 그대로다")
    void isolatesFailingListener() {
        RateLimiter limiter = builder(ONE_PER_MINUTE)
                .listener((policyName, result, waited) -> {
                    throw new IllegalStateException("broken listener");
                })
                .listener(recorder)
                .build()
                .get("post");

        assertTrue(limiter.tryAcquire("userA").isAllowed());

        assertEquals(1, events.size());
    }

    private static RateLimiters.Builder builder(Limit limit) {
        return RateLimiters.builder().policy(RateLimitPolicy.of("post", limit));
    }

    /** 항상 실패하는 저장소. */
    private static final class BrokenStore implements RateLimitStore {

        @Override
        public Snapshot read(String key) {
            throw new IllegalStateException("broken store");
        }

        @Override
        public boolean compareAndSet(String key, byte[] expected, byte[] next, Duration timeToLive) {
            throw new IllegalStateException("broken store");
        }
    }
}