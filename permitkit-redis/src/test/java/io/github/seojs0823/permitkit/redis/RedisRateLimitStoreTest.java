package io.github.seojs0823.permitkit.redis;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import io.github.seojs0823.permitkit.Limit;
import io.github.seojs0823.permitkit.RateLimitPolicy;
import io.github.seojs0823.permitkit.RateLimitStore;
import io.github.seojs0823.permitkit.RateLimiters;
import io.github.seojs0823.permitkit.storetest.RateLimitStoreContract;
import io.lettuce.core.RedisClient;

/**
 * {@link RedisRateLimitStore}에 대한 테스트. {@code localhost:6399}에 Redis가 떠 있어야 한다.
 */
class RedisRateLimitStoreTest extends RateLimitStoreContract {

    private static final Duration TEN_SECONDS = Duration.ofSeconds(10);
    private static final byte[] A = {1, 0, 2};
    private static final byte[] B = {3, 0, 4};

    private static RedisClient client;

    // 테스트끼리, 그리고 이전 실행과 섞이지 않도록 매번 새 키를 쓴다.
    private final String key = "test:" + UUID.randomUUID();
    private RedisRateLimitStore store;

    @Override
    protected RateLimitStore store() {
    	return store;
    }
    
    @Override
    protected void pass(Duration duration) throws InterruptedException {
    	Thread.sleep(duration.plusMillis(50));
    }
    
    @BeforeAll
    static void startClient() {
        client = RedisClient.create("redis://localhost:6399");
    }

    @AfterAll
    static void stopClient() {
        client.shutdown();
    }

    @BeforeEach
    void connect() {
        store = new RedisRateLimitStore(client);
    }

    @AfterEach
    void disconnect() throws Exception {
        store.close();
    }

    @Test
    @DisplayName("저장한 바이트를 그대로 읽는다")
    void readsSavedState() {
        assertNull(store.read(key).state());

        assertTrue(store.compareAndSet(key, null, A, TEN_SECONDS));
        assertArrayEquals(A, store.read(key).state());
        assertTrue(store.compareAndSet(key, A, B, TEN_SECONDS));
        assertArrayEquals(B, store.read(key).state());
    }

    @Test
    @DisplayName("기대한 상태와 다르면 저장하지 않는다")
    void rejectsWhenDifferent() {
        assertFalse(store.compareAndSet(key, A, B, TEN_SECONDS));
        store.compareAndSet(key, null, A, TEN_SECONDS);

        assertFalse(store.compareAndSet(key, null, B, TEN_SECONDS));
        assertFalse(store.compareAndSet(key, B, B, TEN_SECONDS));
        assertArrayEquals(A, store.read(key).state());
    }

    @Test
    @DisplayName("동시에 저장하면 하나만 성공한다")
    void onlyOneWins() throws Exception {
        List<Future<Boolean>> results = new ArrayList<>();
        try (ExecutorService pool = Executors.newFixedThreadPool(16)) {
            for (int i = 0; i < 100; i++) {
                results.add(pool.submit(() -> store.compareAndSet(key, null, A, TEN_SECONDS)));
            }
        }

        int saved = 0;
        for (Future<Boolean> result : results) {
            if (result.get()) {
                saved++;
            }
        }
        assertEquals(1, saved);
    }

    @Test
    @DisplayName("Redis의 시각을 1초보다 자세하게 알려 준다")
    void readsPreciseStoreTime() throws InterruptedException {
        Instant first = store.read(key).storeTime();
        Thread.sleep(5);
        Instant second = store.read(key).storeTime();

        assertTrue(second.isAfter(first));
        assertNotEquals(0, first.getNano() + second.getNano());
    }

    @Test
    @DisplayName("1밀리초보다 짧은 유효 시간도 저장할 수 있다")
    void acceptsVeryShortTimeToLive() throws InterruptedException {
        assertTrue(store.compareAndSet(key, null, A, Duration.ofNanos(1)));

        Thread.sleep(20);
        assertNull(store.read(key).state());
    }

    @Test
    @DisplayName("서버 두 대가 Redis로 한도 하나를 함께 쓴다")
    void sharesLimitBetweenServers() throws Exception {
        try (RedisRateLimitStore anotherStore = new RedisRateLimitStore(client)) {
            RateLimiters serverA = server(store);
            RateLimiters serverB = server(anotherStore);

            assertTrue(serverA.get("post").tryAcquire(key).isAllowed());
            assertTrue(serverB.get("post").tryAcquire(key).isAllowed());
            assertFalse(serverA.get("post").tryAcquire(key).isAllowed());
            assertFalse(serverB.get("post").tryAcquire(key).isAllowed());
        }
    }

    private static RateLimiters server(RateLimitStore store) {
        return RateLimiters.builder()
                .policy(RateLimitPolicy.of("post", Limit.fixedWindow(2, TEN_SECONDS)))
                .store(store)
                .storeTimeout(Duration.ofSeconds(5))
                .build();
    }
}