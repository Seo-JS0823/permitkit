package io.github.seojs0823.permitkit.internal;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Duration;
import java.time.Instant;
import java.time.InstantSource;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import io.github.seojs0823.permitkit.Limit;
import io.github.seojs0823.permitkit.internal.algorithm.FixedWindow;
import io.github.seojs0823.permitkit.internal.algorithm.FixedWindowState;
import io.github.seojs0823.permitkit.internal.algorithm.TokenBucket;
import io.github.seojs0823.permitkit.internal.algorithm.TokenBucketState;

/**
 * {@link MemoryExecutor}의 키별 격리와 동시 요청에서의 정확성을 검증한다.
 */
class MemoryExecutorTest {

    // 테스트 도중 윈도우가 넘어가지 않도록 시계를 고정한다.
    private static final InstantSource CLOCK =
            InstantSource.fixed(Instant.parse("2026-01-01T00:00:00Z"));

    @Test
    @DisplayName("키마다 사용량을 따로 센다")
    void countsPerKey() {
        MemoryExecutor<FixedWindowState> executor = executorWithPermits(1);

        assertTrue(executor.execute("userA").allowed());
        assertFalse(executor.execute("userA").allowed());
        // userA가 한도를 다 써도 userB에는 영향이 없다.
        assertTrue(executor.execute("userB").allowed());
    }

    @Test
    @DisplayName("여러 스레드가 동시에 요청해도 한도만큼만 허용한다")
    void neverExceedsLimitUnderConcurrency() throws InterruptedException {
        int threads = 16;
        int requestsPerThread = 1_000;
        int permits = 5_000;

        MemoryExecutor<FixedWindowState> executor = executorWithPermits(permits);
        AtomicInteger allowed = new AtomicInteger();
        // 스레드가 최대한 겹쳐 실행되도록 준비된 뒤 함께 출발시킨다.
        CountDownLatch start = new CountDownLatch(1);

        // 블록을 벗어날 때 close()가 모든 작업이 끝나기를 기다린다.
        try (ExecutorService pool = Executors.newFixedThreadPool(threads)) {
            for (int i = 0; i < threads; i++) {
                pool.submit(() -> {
                    start.await();
                    for (int j = 0; j < requestsPerThread; j++) {
                        if (executor.execute("post").allowed()) {
                            allowed.incrementAndGet();
                        }
                    }
                    return null;
                });
            }
            start.countDown();
        }

        // 16,000번 요청했지만 정확히 5,000번만 허용되어야 한다.
        assertEquals(permits, allowed.get());
    }

    @Test
    @DisplayName("토큰 버킷도 같은 실행기에서 동작한다")
    void worksWithTokenBucket() {
    	TokenBucket algorithm = new TokenBucket(Limit.tokenBucket(1, Duration.ofMinutes(1)));
    	
    	MemoryExecutor<TokenBucketState> executor = new MemoryExecutor<>(algorithm, CLOCK);
    	
    	assertTrue(executor.execute("userA").allowed());
    	assertFalse(executor.execute("userA").allowed());
    }
    
    private static MemoryExecutor<FixedWindowState> executorWithPermits(long permits) {
        FixedWindow algorithm =
                new FixedWindow(Limit.fixedWindow(permits, Duration.ofMinutes(1)));
        return new MemoryExecutor<>(algorithm, CLOCK);
    }
}