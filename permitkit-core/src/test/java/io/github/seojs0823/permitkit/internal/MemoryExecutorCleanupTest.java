package io.github.seojs0823.permitkit.internal;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

import java.time.Duration;
import java.time.Instant;
import java.util.List;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import io.github.seojs0823.permitkit.Limit;
import io.github.seojs0823.permitkit.RateLimitType;
import io.github.seojs0823.permitkit.internal.algorithm.Algorithm;
import io.github.seojs0823.permitkit.internal.algorithm.AlgorithmFactory;
import io.github.seojs0823.permitkit.internal.algorithm.Decision;
import io.github.seojs0823.permitkit.internal.algorithm.FixedWindow;
import io.github.seojs0823.permitkit.internal.algorithm.FixedWindowState;

/**
 * {@link MemoryExecutor}의 만료 상태 정리를 검증한다.
 *
 * <p>메모리가 회수되는지와 함께, 정리 때문에 아직 필요한 사용량이 사라지지 않는지
 * 확인한다.
 */
class MemoryExecutorCleanupTest {

    private static final Duration TEN_SECONDS = Duration.ofSeconds(10);

    private final FakeTime time = new FakeTime();

    // 10초에 1번
    private final FixedWindow algorithm =
            new FixedWindow(Limit.fixedWindow(1, TEN_SECONDS));

    @Test
    @DisplayName("만료된 상태만 지우고 아직 필요한 상태는 남긴다")
    void removesOnlyExpired() {
        MemoryExecutor<FixedWindowState> executor = new MemoryExecutor<>(algorithm, time);
        executor.execute("old");
        time.sleep(Duration.ofSeconds(6));
        executor.execute("recent");
        time.sleep(Duration.ofSeconds(4)); // old는 10초, recent는 4초가 지났다.

        executor.removeExpired();

        assertEquals(1, executor.size());
        assertFalse(executor.execute("recent").allowed());
    }

    @Test
    @DisplayName("청소할 때가 되면 다음 요청이 알아서 청소한다")
    void cleansUpAutomatically() {
        MemoryExecutor<FixedWindowState> executor = new MemoryExecutor<>(algorithm, time);
        for (int i = 0; i < 1_000; i++) {
            executor.execute("user" + i);
        }
        assertEquals(1_000, executor.size());

        time.sleep(Duration.ofMinutes(1));
        executor.execute("newUser");

        assertEquals(1, executor.size());
    }
    
    @Test
    @DisplayName("1분이 지나기 전에는 만료된 상태가 있어도 청소하지 않는다")
    void waitsUntilCleanupIsDue() {
        MemoryExecutor<FixedWindowState> executor = new MemoryExecutor<>(algorithm, time);
        executor.execute("old");

        time.sleep(Duration.ofSeconds(59)); // old는 이미 만료되었다.
        executor.execute("first");
        assertEquals(2, executor.size());

        time.sleep(Duration.ofSeconds(1)); // 이제 1분이 되었다.
        executor.execute("second");
        assertEquals(2, executor.size()); // old는 지워지고 first와 second가 남는다.
    }

    @Test
    @DisplayName("지우려는 순간 새로 저장된 상태는 지우지 않는다")
    void keepsStateSavedDuringCleanup() {
        InterruptingAlgorithm interrupting = new InterruptingAlgorithm(algorithm);
        MemoryExecutor<FixedWindowState> executor = new MemoryExecutor<>(interrupting, time);
        executor.execute("userA");
        time.sleep(TEN_SECONDS);

        // 청소가 만료를 확인하는 틈에 userA의 새 요청이 끼어들어 한도를 다 쓴다.
        interrupting.duringCheck = () -> executor.execute("userA");
        executor.removeExpired();

        // 새 상태가 지워졌다면 한도를 넘었는데도 또 허용된다.
        assertFalse(executor.execute("userA").allowed());
    }

    @ParameterizedTest
    @EnumSource(RateLimitType.class)
    @DisplayName("키 100만 개가 모두 만료된 뒤 정리하면 하나도 남지 않는다")
    void removeEveryExpiredState(RateLimitType type) {
    	MemoryExecutor<?> executor = new MemoryExecutor<>(algorithm(type), time);
    	for (int i = 0; i < 1_000_000; i++) {
    		executor.execute("user" + i);
    	}
    	assertEquals(1_000_000, executor.size());
    	
    	time.sleep(TEN_SECONDS);
    	executor.removeExpired();
    	
    	assertEquals(0, executor.size());
    }
    
    private static Algorithm<?> algorithm(RateLimitType type) {
    	return AlgorithmFactory.createAll(List.of(switch (type) {
		    	case FIXED_WINDOW -> Limit.fixedWindow(1, TEN_SECONDS);
		    	case TOKEN_BUCKET -> Limit.tokenBucket(1, TEN_SECONDS);
		    	case SLIDING_WINDOW_LOG -> Limit.slidingWindowLog(1, TEN_SECONDS);
		    	case LEAKY_BUCKET -> Limit.leakyBucket(1, TEN_SECONDS);
    	}));
    }
    
    /**
     * 만료 확인과 삭제 사이의 경쟁 상태를 재현하기 위해, 만료를 확인하는 순간 다른 작업을
     * 실행하는 {@link Algorithm}.
     */
    private static final class InterruptingAlgorithm implements Algorithm<FixedWindowState> {

        private final Algorithm<FixedWindowState> original;
        private Runnable duringCheck = () -> { };

        private InterruptingAlgorithm(Algorithm<FixedWindowState> original) {
            this.original = original;
        }

        @Override
        public FixedWindowState initialState(Instant now) {
            return original.initialState(now);
        }

        @Override
        public Decision<FixedWindowState> decide(FixedWindowState current, Instant now) {
            return original.decide(current, now);
        }

        @Override
        public Instant expiresAt(FixedWindowState state) {
            duringCheck.run();
            return original.expiresAt(state);
        }
    }
}