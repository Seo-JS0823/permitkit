package io.github.seojs0823.permitkit.internal.algorithm;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import io.github.seojs0823.permitkit.Limit;

/**
 * {@link SlidingWindowLog}의 판정과 상태의 불변성을 검증한다.
 *
 * <p>같은 요청을 {@link FixedWindow}에도 보내, 윈도우 경계에서 한도를 넘지 않는 차이를
 * 확인한다.
 */
class SlidingWindowLogTest {

    private static final Instant START = Instant.parse("2026-01-01T00:00:00Z");
    private static final Duration ONE_MINUTE = Duration.ofMinutes(1);

    private final SlidingWindowLog algorithm =
            new SlidingWindowLog(Limit.slidingWindowLog(2, ONE_MINUTE));

    @Test
    @DisplayName("자리가 있으면 허용하고 시각을 기록한다")
    void allowsAndRecords() {
        Decision<SlidingWindowLogState> decision =
                algorithm.decide(algorithm.initialState(START), START);

        assertTrue(decision.allowed());
        assertEquals(new SlidingWindowLogState(List.of(START)), decision.nextState());
    }

    @Test
    @DisplayName("자리가 없으면 거부하고 가장 오래된 기록이 빠질 때까지의 시간을 알려 준다")
    void rejectsWhenFull() {
        SlidingWindowLogState full =
                new SlidingWindowLogState(List.of(START, START.plusSeconds(20)));

        Decision<SlidingWindowLogState> decision =
                algorithm.decide(full, START.plusSeconds(50));

        assertFalse(decision.allowed());
        assertEquals(Duration.ofSeconds(10), decision.retryAfter());
    }

    @Test
    @DisplayName("고정 윈도우가 놓치는 경계의 몰림을 막는다")
    void strictAtBoundary() {
        FixedWindow fixedWindow = new FixedWindow(Limit.fixedWindow(2, ONE_MINUTE));

        // 고정 윈도우: 59, 60, 61초의 3번이 모두 통과한다. 한도는 2번인데도.
        assertEquals(4, countAllowed(fixedWindow, 0, 59, 60, 61));
        // 로그: 61초에 돌아보면 59초와 60초의 기록이 있으므로 거부한다.
        assertEquals(3, countAllowed(algorithm, 0, 59, 60, 61));
    }

    @Test
    @DisplayName("기록을 추가해도 원래 상태는 바뀌지 않는다")
    void addDoesNotChangeOriginal() {
        SlidingWindowLogState before = new SlidingWindowLogState(List.of(START));
        SlidingWindowLogState after = before.add(START.plusSeconds(1));

        assertEquals(1, before.count());
        assertEquals(2, after.count());
    }

    @Test
    @DisplayName("밖에서 원본 리스트를 고쳐도 상태는 그대로다")
    void copiesList() {
        List<Instant> original = new ArrayList<>(List.of(START));
        SlidingWindowLogState state = new SlidingWindowLogState(original);

        original.clear();

        assertEquals(1, state.count());
    }
    
    @Test
    @DisplayName("null은 받자마자 거부한다")
    void rejectsNull() {
        SlidingWindowLogState empty = SlidingWindowLogState.empty();

        assertThrows(NullPointerException.class, () -> new SlidingWindowLogState(null));
        assertThrows(NullPointerException.class, () -> empty.add(null));
        assertThrows(NullPointerException.class, () -> empty.removeUntil(null));
        assertThrows(NullPointerException.class, () -> algorithm.decide(null, START));
        assertThrows(NullPointerException.class, () -> algorithm.decide(empty, null));
    }

    /**
     * {@code START}에서 지정한 초가 지난 시각마다 요청을 보내고 허용된 횟수를 센다.
     */
    private static <S> int countAllowed(Algorithm<S> algorithm, long... seconds) {
        S state = algorithm.initialState(START);
        int allowed = 0;
        for (long second : seconds) {
            Decision<S> decision = algorithm.decide(state, START.plusSeconds(second));
            if (decision.allowed()) {
                allowed++;
            }
            state = decision.nextState();
        }
        return allowed;
    }
}