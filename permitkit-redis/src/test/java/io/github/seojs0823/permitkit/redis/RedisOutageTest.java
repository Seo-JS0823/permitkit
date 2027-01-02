package io.github.seojs0823.permitkit.redis;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Duration;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import io.github.seojs0823.permitkit.Limit;
import io.github.seojs0823.permitkit.OnStoreFailure;
import io.github.seojs0823.permitkit.RateLimitPolicy;
import io.github.seojs0823.permitkit.RateLimitResult;
import io.github.seojs0823.permitkit.RateLimitResult.Outcome;
import io.github.seojs0823.permitkit.RateLimiter;
import io.github.seojs0823.permitkit.RateLimiters;
import io.lettuce.core.RedisClient;

/**
 * Redis가 느리거나 끊겼을 때와 돌아왔을 때를 확인한다(품질 속성 QA-08, QA-09).
 * {@code localhost:6399}에 Redis가 떠 있어야 한다.
 */
class RedisOutageTest {

    /** 기본 제한 시간은 100ms다. 바쁜 컴퓨터에서도 실패하지 않게 넉넉히 잡는다. */
    private static final Duration FAST_ENOUGH = Duration.ofSeconds(1);

    private final String key = "test:" + UUID.randomUUID();
    private UnstableNetwork network;
    private RedisClient client;
    private RedisRateLimitStore store;

    @BeforeEach
    void connect() throws Exception {
        network = new UnstableNetwork();
        client = RedisClient.create(network.uri());
        store = new RedisRateLimitStore(client);
    }

    @AfterEach
    void disconnect() throws Exception {
        store.close();
        client.shutdown(Duration.ZERO, Duration.ofSeconds(1));
        network.close();
    }

    @Test
    @DisplayName("연결이 끊겨도 빨리 거부하고, 한도 초과와 구분한다")
    void rejectsQuicklyWhenDisconnected() throws Exception {
        RateLimiter limiter = limiter(OnStoreFailure.DENY);
        assertEquals(Outcome.ALLOWED, limiter.tryAcquire(key).outcome());

        network.disconnect();

        for (int i = 0; i < 5; i++) {
            RateLimitResult result = acquireQuickly(limiter);
            assertEquals(Outcome.STORE_FAILURE, result.outcome());
            assertFalse(result.isAllowed());
        }
    }

    @Test
    @DisplayName("응답이 5초씩 걸려도 빨리 거부한다")
    void rejectsQuicklyWhenSlow() {
        RateLimiter limiter = limiter(OnStoreFailure.DENY);
        assertEquals(Outcome.ALLOWED, limiter.tryAcquire(key).outcome());

        network.delayResponses(5_000);

        RateLimitResult result = acquireQuickly(limiter);
        assertEquals(Outcome.STORE_FAILURE, result.outcome());
        assertFalse(result.isAllowed());
    }

    @Test
    @DisplayName("장애 때 허용하도록 정했으면 빨리 허용한다")
    void allowsQuicklyWhenConfigured() throws Exception {
        RateLimiter limiter = limiter(OnStoreFailure.ALLOW);
        assertEquals(Outcome.ALLOWED, limiter.tryAcquire(key).outcome());

        network.disconnect();

        RateLimitResult result = acquireQuickly(limiter);
        assertEquals(Outcome.STORE_FAILURE, result.outcome());
        assertTrue(result.isAllowed());
    }

    @ParameterizedTest(name = "{0}ms 동안 끊김")
    @ValueSource(longs = {1_000, 10_000})
    @DisplayName("끊겼다가 돌아오면 다시 시작하지 않아도 5초 안에 판정한다")
    void recoversWithoutRestart(long outageMillis) throws Exception {
    		RateLimiter limiter = limiter(OnStoreFailure.DENY);
    		assertEquals(Outcome.ALLOWED, limiter.tryAcquire(key).outcome());
    		
    		network.disconnect();
    		Thread.sleep(outageMillis);
    		assertEquals(Outcome.STORE_FAILURE, limiter.tryAcquire(key).outcome());
    		network.reconnect();
    		
    		assertTrue(recoversWithin(limiter, Duration.ofSeconds(5)));
    }
    
    @Test
    @DisplayName("끊겼다는 신호 없이 연결이 죽어도 5초 안에 판정한다")
    void recoversFromSilentConnection() throws Exception {
        RateLimiter limiter = limiter(OnStoreFailure.DENY);
        assertEquals(Outcome.ALLOWED, limiter.tryAcquire(key).outcome());

        network.silence();

        assertEquals(Outcome.STORE_FAILURE, limiter.tryAcquire(key).outcome());
        assertTrue(recoversWithin(limiter, Duration.ofSeconds(5)));
    }
    
    @ParameterizedTest(name = "끊김 신호 {0}")
    @ValueSource(booleans = {false, true})
    @DisplayName("새 연결까지 대답이 없다가 돌아와도 5초 안에 판정한다")
    void recoversWhenNewConnectionsGetNoResponse(boolean disconnected) throws Exception {
        RateLimiter limiter = limiter(OnStoreFailure.DENY);
        assertEquals(Outcome.ALLOWED, limiter.tryAcquire(key).outcome());

        network.ignoreAll();
        if (disconnected) {
            network.disconnect();
            network.reconnect();
        }
        Thread.sleep(4_000);
        assertEquals(Outcome.STORE_FAILURE, limiter.tryAcquire(key).outcome());
        network.acceptNewConnections();

        assertTrue(recoversWithin(limiter, Duration.ofSeconds(5)));
    }

    
    @Test
    @DisplayName("장애로 처리한 요청은 Redis가 돌아온 뒤에도 한도를 쓰지 않는다")
    void doesNotSpendLimitOnFailedRequests() throws Exception {
        RateLimiter limiter = RateLimiters.builder()
                .policy(RateLimitPolicy.of("outage", Limit.fixedWindow(5, Duration.ofHours(1))))
                .store(store)
                .build()
                .get("outage");
        assertEquals(Outcome.ALLOWED, limiter.tryAcquire(key).outcome());

        network.disconnect();
        for (int i = 0; i < 10; i++) {
            assertEquals(Outcome.STORE_FAILURE, limiter.tryAcquire(key).outcome());
        }
        Thread.sleep(1_500);
        network.reconnect();

        assertTrue(recoversWithin(limiter, Duration.ofSeconds(5)));
        // 5번 중 끊기 전에 1번, 복구를 확인하며 1번을 썼으므로 정확히 3번 남는다.
        assertRemaining(3, limiter);
    }
    
    @Test
    @DisplayName("응답만 사라진 요청을 Lettuce가 다시 실행하지 않는다")
    void doesNotReplayRequestWhenResponseIsLost() throws Exception {
        RateLimiter limiter = RateLimiters.builder()
                .policy(RateLimitPolicy.of("outage", Limit.fixedWindow(5, Duration.ofHours(1))))
                .store(store)
                .build()
                .get("outage");
        assertEquals(Outcome.ALLOWED, limiter.tryAcquire(key).outcome());

        // 가상 스레드가 늦게 시작하는 상황을 만들어, Lettuce가 먼저 다시 연결할 틈을 준다.
        network.dropNextResponse(() -> blockVirtualThreads(Duration.ofMillis(300)));
        assertEquals(Outcome.STORE_FAILURE, limiter.tryAcquire(key).outcome());
        Thread.sleep(500);

        assertTrue(recoversWithin(limiter, Duration.ofSeconds(5)));
        // 처음에 1번, 응답이 사라진 요청이 1번, 복구를 확인하며 1번을 썼다.
        assertRemaining(2, limiter);
    }

    /** 가상 스레드를 실행하는 스레드를 모두 붙잡아, 새 가상 스레드가 시작하지 못하게 한다. */
    private static void blockVirtualThreads(Duration duration) {
        int carriers = Runtime.getRuntime().availableProcessors();
        CountDownLatch blocked = new CountDownLatch(carriers);
        for (int i = 0; i < carriers; i++) {
            Thread.ofVirtual().start(() -> {
                // Java 21의 가상 스레드는 synchronized 안에서 기다리면 자리를 비켜 주지 않는다.
                synchronized (new Object()) {
                    blocked.countDown();
                    try {
                        Thread.sleep(duration);
                    } catch (InterruptedException e) {
                        Thread.currentThread().interrupt();
                    }
                }
            });
        }
        try {
            blocked.await();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    /** 정확히 {@code count}번만 더 허용되는지 확인한다. */
    private void assertRemaining(int count, RateLimiter limiter) {
        for (int i = 0; i < count; i++) {
            assertEquals(Outcome.ALLOWED, limiter.tryAcquire(key).outcome());
        }
        assertEquals(Outcome.REJECTED, limiter.tryAcquire(key).outcome());
    }

    private RateLimiter limiter(OnStoreFailure onStoreFailure) {
        return RateLimiters.builder()
                .policy(RateLimitPolicy.of("outage", Limit.fixedWindow(1_000, Duration.ofHours(1))))
                .store(store)
                .onStoreFailure(onStoreFailure)
                .build()
                .get("outage");
    }

    private RateLimitResult acquireQuickly(RateLimiter limiter) {
        long start = System.nanoTime();
        RateLimitResult result = limiter.tryAcquire(key);
        Duration elapsed = Duration.ofNanos(System.nanoTime() - start);
        assertTrue(elapsed.compareTo(FAST_ENOUGH) < 0, "took " + elapsed);
        return result;
    }

    /** 정상 판정이 나올 때까지 되풀이해 요청한다. 시간 안에 나오지 않으면 {@code false}다. */
    private boolean recoversWithin(RateLimiter limiter, Duration limit) throws InterruptedException {
        long deadline = System.nanoTime() + limit.toNanos();
        while (System.nanoTime() < deadline) {
            if (limiter.tryAcquire(key).outcome() == Outcome.ALLOWED) {
                return true;
            }
            Thread.sleep(50);
        }
        return false;
    }
}