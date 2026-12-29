package io.github.seojs0823.permitkit.redis;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import io.github.seojs0823.permitkit.Limit;
import io.github.seojs0823.permitkit.RateLimitPolicy;
import io.github.seojs0823.permitkit.RateLimitResult;
import io.github.seojs0823.permitkit.RateLimitResult.Outcome;
import io.github.seojs0823.permitkit.RateLimiter;
import io.github.seojs0823.permitkit.RateLimiters;
import io.lettuce.core.RedisClient;

/**
 * Redis 저장소를 지정한 {@link RateLimiters}에 대한 테스트.
 */
class RedisRateLimitersTest {

    private static RedisClient client;

    private final RedisRateLimitStore store = new RedisRateLimitStore(client);
    private final String key = UUID.randomUUID().toString();

    @BeforeAll
    static void createClient() {
        client = RedisClient.create("redis://localhost:6399");
    }

    @AfterAll
    static void shutdownClient() {
        client.shutdown();
    }

    @AfterEach
    void closeStore() {
        store.close();
    }

    @Test
    @DisplayName("한 키에 요청이 몰려도 저장소 장애 없이 한도만큼 허용한다")
    void decidesHotKeyWithoutFailure() throws Exception {
        RateLimiter limiter = limiter(Limit.tokenBucket(60, Duration.ofHours(60)));
        List<Future<RateLimitResult>> results = new ArrayList<>();
        try (ExecutorService pool = Executors.newFixedThreadPool(100)) {
            for (int i = 0; i < 100; i++) {
                results.add(pool.submit(() -> limiter.tryAcquire(key)));
            }
        }

        int allowed = 0;
        int failed = 0;
        for (Future<RateLimitResult> result : results) {
            switch (result.get().outcome()) {
                case ALLOWED -> allowed++;
                case STORE_FAILURE -> failed++;
                case REJECTED -> { }
            }
        }
        assertEquals(0, failed);
        assertEquals(60, allowed);
    }

    @Test
    @DisplayName("여러 한도를 함께 적용한다")
    void appliesEveryLimit() {
        RateLimiter limiter = limiter(
                Limit.slidingWindowLog(10, Duration.ofMinutes(1)),
                Limit.fixedWindow(2, Duration.ofHours(1)));

        assertTrue(limiter.tryAcquire(key).isAllowed());
        assertTrue(limiter.tryAcquire(key).isAllowed());
        assertEquals(Outcome.REJECTED, limiter.tryAcquire(key).outcome());
    }

    @Test
    @DisplayName("Redis가 알려 준 시간만큼 기다리면 허용한다")
    void waitsForRetryAfter() throws InterruptedException {
        RateLimiter limiter = limiter(Limit.leakyBucket(1, Duration.ofMillis(300)));

        assertTrue(limiter.tryAcquire(key).isAllowed());
        assertFalse(limiter.tryAcquire(key).isAllowed());
        assertTrue(limiter.tryAcquire(key, Duration.ofSeconds(5)).isAllowed());
    }

    @Test
    @DisplayName("Redis를 쓸 수 없으면 예외 대신 저장소 장애로 알린다")
    void reportsStoreFailure() {
        RateLimiter limiter = limiter(Limit.fixedWindow(5, Duration.ofMinutes(1)));
        store.close();

        RateLimitResult result = limiter.tryAcquire(key);

        assertEquals(Outcome.STORE_FAILURE, result.outcome());
        assertFalse(result.isAllowed());
    }

    private RateLimiter limiter(Limit... limits) {
        return RateLimiters.builder()
                .policy(RateLimitPolicy.of("post", limits))
                .store(store)
                .storeTimeout(Duration.ofSeconds(5))
                .build()
                .get("post");
    }
}