package io.github.seojs0823.permitkit.internal;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Duration;
import java.time.InstantSource;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import io.github.seojs0823.permitkit.Limit;
import io.github.seojs0823.permitkit.RateLimitStore;
import io.github.seojs0823.permitkit.internal.algorithm.AlgorithmFactory;
import io.github.seojs0823.permitkit.internal.algorithm.CompositeState;
import io.github.seojs0823.permitkit.internal.algorithm.Decision;
import io.github.seojs0823.permitkit.internal.codec.StateCodecFactory;

/**
 * {@link StoreExecutor}에 대한 테스트. 저장소 하나를 함께 쓰는 실행기 여러 개로 여러 서버를
 * 흉내 낸다.
 */
class StoreExecutorTest {

    private static final Duration ONE_MINUTE = Duration.ofMinutes(1);
    private static final int MAX_ATTEMPTS = 3;

    private final FakeTime time = new FakeTime();
    private final SpyStore store = new SpyStore(new MapRateLimitStore(time));

    @Test
    @DisplayName("서버가 여러 대여도 한도 하나를 함께 쓴다")
    void sharesLimitBetweenServers() {
        StoreExecutor<CompositeState> serverA = server(2, time);
        StoreExecutor<CompositeState> serverB = server(2, time);

        assertTrue(serverA.execute("userA").allowed());
        assertTrue(serverB.execute("userA").allowed());
        assertFalse(serverA.execute("userA").allowed());
        assertFalse(serverB.execute("userA").allowed());

        time.sleep(ONE_MINUTE);
        assertTrue(serverA.execute("userA").allowed());
    }

    @Test
    @DisplayName("서버의 시계가 틀려도 저장소의 시각으로 판정한다")
    void usesStoreTime() {
        InstantSource wrongClock = InstantSource.offset(time, Duration.ofHours(1));
        assertTrue(server(1, time).execute("userA").allowed());

        Decision<CompositeState> decision = server(1, wrongClock).execute("userA");

        assertFalse(decision.allowed());
        assertEquals(ONE_MINUTE, decision.retryAfter());
    }

    @Test
    @DisplayName("거부하면 저장하지 않는다")
    void doesNotSaveWhenRejected() {
        StoreExecutor<CompositeState> server = server(1, time);
        server.execute("userA");
        store.saveCount = 0;

        assertFalse(server.execute("userA").allowed());
        assertEquals(0, store.saveCount);
    }

    @Test
    @DisplayName("그사이 다른 서버가 상태를 바꾸면 처음부터 다시 판정한다")
    void decidesAgainWhenStateChanged() {
        StoreExecutor<CompositeState> serverA = server(1, time);
        StoreExecutor<CompositeState> serverB = server(1, time);
        // A가 허용으로 판정하고 저장하기 직전에 B가 마지막 한 번을 먼저 쓴다.
        store.beforeNextSave = () -> assertTrue(serverB.execute("userA").allowed());

        assertFalse(serverA.execute("userA").allowed());
    }

    @Test
    @DisplayName("최대 횟수까지 저장하지 못하면 포기하고 알린다")
    void givesUpAfterMaxAttempts() {
        store.alwaysConflict = true;

        assertThrows(StoreFailureException.class, () -> server(1, time).execute("userA"));
        assertEquals(MAX_ATTEMPTS, store.saveCount);
    }

    @Test
    @DisplayName("저장소의 예외는 원인과 함께 전달한다")
    void keepsCauseOfStoreFailure() {
        RuntimeException cause = new IllegalStateException("connection refused");
        store.beforeNextSave = () -> {
            throw cause;
        };

        StoreFailureException thrown = assertThrows(StoreFailureException.class,
                () -> server(1, time).execute("userA"));

        assertSame(cause, thrown.getCause());
    }

    @Test
    @DisplayName("저장된 상태를 해석할 수 없으면 저장소의 문제로 알린다")
    void rejectsUnreadableState() {
        store.compareAndSet("userA", null, new byte[] {99}, ONE_MINUTE);

        assertThrows(StoreFailureException.class, () -> server(1, time).execute("userA"));
    }

    @Test
    @DisplayName("여러 스레드가 동시에 요청해도 한도를 지킨다")
    void neverExceedsUnderConcurrency() throws Exception {
        int permits = 100;
        // 저장은 많아야 100번 성공하므로, 한 요청이 밀려나는 것도 많아야 100번이다.
        List<Limit> limits = List.of(Limit.fixedWindow(permits, ONE_MINUTE));
        StoreExecutor<CompositeState> server = new StoreExecutor<>(
        		AlgorithmFactory.createAll(limits),
        		StateCodecFactory.createAll(limits),
        		new MapRateLimitStore(time), time, permits + 1);
        List<Future<Integer>> results = new ArrayList<>();

        try (ExecutorService pool = Executors.newFixedThreadPool(16)) {
            for (int i = 0; i < 16; i++) {
                results.add(pool.submit(() -> {
                    int allowed = 0;
                    for (int j = 0; j < 200; j++) {
                        if (server.execute("userA").allowed()) {
                            allowed++;
                        }
                    }
                    return allowed;
                }));
            }
        }

        int total = 0;
        for (Future<Integer> result : results) {
            total += result.get();
        }
        assertEquals(permits, total);
    }

    private StoreExecutor<CompositeState> server(long permits, InstantSource clock) {
    		List<Limit> limits = List.of(Limit.fixedWindow(permits, ONE_MINUTE));
    		return new StoreExecutor<>(
    				AlgorithmFactory.createAll(limits),
    				StateCodecFactory.createAll(limits),
    				store,
    				clock,
    				MAX_ATTEMPTS);
    }

    /**
     * 실제 저장소를 감싸, 저장을 몇 번 시도했는지 세고 원하는 순간에 끼어드는 저장소.
     */
    private static final class SpyStore implements RateLimitStore {

        private final RateLimitStore delegate;
        private int saveCount;
        private boolean alwaysConflict;
        private Runnable beforeNextSave;

        private SpyStore(RateLimitStore delegate) {
            this.delegate = delegate;
        }

        @Override
        public Snapshot read(String key) {
            return delegate.read(key);
        }

        @Override
        public boolean compareAndSet(
                String key, byte[] expected, byte[] next, Duration timeToLive) {
            saveCount++;
            if (beforeNextSave != null) {
                // 끼어든 쪽의 저장에서 다시 실행되지 않도록 먼저 비운다.
                Runnable action = beforeNextSave;
                beforeNextSave = null;
                action.run();
            }
            return !alwaysConflict && delegate.compareAndSet(key, expected, next, timeToLive);
        }
    }
}