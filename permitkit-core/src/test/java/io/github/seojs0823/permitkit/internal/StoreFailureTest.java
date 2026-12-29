package io.github.seojs0823.permitkit.internal;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTimeoutPreemptively;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Duration;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import io.github.seojs0823.permitkit.Limit;
import io.github.seojs0823.permitkit.OnStoreFailure;
import io.github.seojs0823.permitkit.RateLimitPolicy;
import io.github.seojs0823.permitkit.RateLimitResult;
import io.github.seojs0823.permitkit.RateLimitResult.Outcome;
import io.github.seojs0823.permitkit.RateLimitStore;
import io.github.seojs0823.permitkit.RateLimiters;

/**
 * 저장소에 장애가 났을 때의 동작에 대한 테스트.
 */
class StoreFailureTest {

    private static final Limit ONE_PER_MINUTE = Limit.fixedWindow(1, Duration.ofMinutes(1));
    private static final RateLimitPolicy LOGIN = RateLimitPolicy.of("login", ONE_PER_MINUTE);
    private static final RateLimitPolicy READ = RateLimitPolicy.of("read", ONE_PER_MINUTE);

    private final FakeTime time = new FakeTime();
    private final UnstableStore store = new UnstableStore(new MapRateLimitStore(time));

    @Test
    @DisplayName("설정하지 않으면 거부하고, 이유와 원인을 알려 준다")
    void deniesByDefault() {
        RateLimiters limiters = builder().policy(LOGIN).build();
        store.failure = new IllegalStateException("connection refused");

        RateLimitResult result = limiters.get("login").tryAcquire("userA");

        assertFalse(result.isAllowed());
        assertEquals(Outcome.STORE_FAILURE, result.outcome());
        assertSame(store.failure, result.failureCause().orElseThrow().getCause());
    }

    @Test
    @DisplayName("허용하도록 설정해도 이유는 저장소 장애로 남는다")
    void keepsOutcomeWhenAllowed() {
        RateLimiters limiters = builder()
                .policy(READ)
                .onStoreFailure(OnStoreFailure.ALLOW)
                .build();
        store.failure = new IllegalStateException("connection refused");

        RateLimitResult result = limiters.get("read").tryAcquire("userA");

        assertTrue(result.isAllowed());
        assertEquals(Outcome.STORE_FAILURE, result.outcome());
    }

    @Test
    @DisplayName("정책마다 다르게 정할 수 있다")
    void usesSettingOfEachPolicy() {
        RateLimiters limiters = builder()
                .policy(LOGIN)
                .policy(READ, OnStoreFailure.ALLOW)
                .build();
        store.failure = new IllegalStateException("connection refused");

        assertFalse(limiters.get("login").tryAcquire("userA").isAllowed());
        assertTrue(limiters.get("read").tryAcquire("userA").isAllowed());
    }

    @Test
    @DisplayName("기다리는 요청도 저장소 장애면 기다리지 않고 바로 알린다")
    void doesNotWaitForStore() {
        RateLimiters limiters = builder().policy(LOGIN).build();
        store.failure = new IllegalStateException("connection refused");

        // 바로 돌려주지 않으면 끝없이 반복하므로 2초가 지나면 실패로 끝낸다.
        RateLimitResult result = assertTimeoutPreemptively(Duration.ofSeconds(2),
                () -> limiters.get("login").tryAcquire("userA", Duration.ofSeconds(10)));

        assertEquals(Outcome.STORE_FAILURE, result.outcome());
        assertEquals(1, store.readCount);
    }

    @Test
    @DisplayName("저장소가 복구되면 다시 한도를 적용한다")
    void appliesLimitAfterRecovery() {
        RateLimiters limiters = builder().policy(READ, OnStoreFailure.ALLOW).build();
        store.failure = new IllegalStateException("connection refused");
        limiters.get("read").tryAcquire("userA");
        store.failure = null;

        RateLimitResult first = limiters.get("read").tryAcquire("userA");
        RateLimitResult second = limiters.get("read").tryAcquire("userA");

        assertEquals(Outcome.ALLOWED, first.outcome());
        assertTrue(first.failureCause().isEmpty());
        assertEquals(Outcome.REJECTED, second.outcome());
    }

    @Test
    @DisplayName("null은 거부한다")
    void rejectsNull() {
        assertThrows(NullPointerException.class, () -> builder().onStoreFailure(null));
        assertThrows(NullPointerException.class, () -> builder().policy(LOGIN, null));
    }

    private RateLimiters.Builder builder() {
        return RateLimiters.builder()
        		.store(store)
        		.storeTimeout(Duration.ofSeconds(5))
        		.clock(time);
    }

    /**
     * {@code failure}를 지정한 동안 모든 연산이 실패하는 저장소.
     */
    private static final class UnstableStore implements RateLimitStore {

        private final RateLimitStore delegate;
        private RuntimeException failure;
        private int readCount;

        private UnstableStore(RateLimitStore delegate) {
            this.delegate = delegate;
        }

        @Override
        public Snapshot read(String key) {
            readCount++;
            failIfUnstable();
            return delegate.read(key);
        }

        @Override
        public boolean compareAndSet(
                String key, byte[] expected, byte[] next, Duration timeToLive) {
            failIfUnstable();
            return delegate.compareAndSet(key, expected, next, timeToLive);
        }

        private void failIfUnstable() {
            if (failure != null) {
                throw failure;
            }
        }
    }
}