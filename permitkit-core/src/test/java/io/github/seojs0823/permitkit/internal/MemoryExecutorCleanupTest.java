package io.github.seojs0823.permitkit.internal;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

import java.time.Duration;
import java.time.Instant;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import io.github.seojs0823.permitkit.Limit;
import io.github.seojs0823.permitkit.internal.algorithm.Algorithm;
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