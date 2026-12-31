package io.github.seojs0823.permitkit.internal.algorithm;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Duration;
import java.time.Instant;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import io.github.seojs0823.permitkit.Limit;

/**
 * {@link LeakyBucket}의 판정과 다음 상태를 검증한다.
 *
 * <p>알고리즘이 시계를 읽지 않으므로 상태와 시각을 직접 전달하여 경계를 확인한다.
 */
class LeakyBucketTest {

    private static final Instant START = Instant.parse("2026-01-01T00:00:00Z");

    // 1초에 20번 = 50ms마다 하나씩
    private final LeakyBucket algorithm =
            new LeakyBucket(Limit.leakyBucket(20, Duration.ofSeconds(1)));

    @Test
    @DisplayName("첫 요청은 허용하고 다음 가능 시각을 50ms 뒤로 정한다")
    void allowsFirst() {
        Decision<LeakyBucketState> decision =
                algorithm.decide(algorithm.initialState(START), START);

        assertTrue(decision.allowed());
        assertEquals(new LeakyBucketState(START.plusMillis(50)), decision.nextState());
    }

    @Test
    @DisplayName("간격이 지나지 않았으면 거부하고 남은 시간을 알려 준다")
    void rejectsTooEarly() {
        LeakyBucketState state = new LeakyBucketState(START.plusMillis(50));

        Decision<LeakyBucketState> decision =
                algorithm.decide(state, START.plusMillis(10));

        assertFalse(decision.allowed());
        assertEquals(Duration.ofMillis(40), decision.retryAfter());
        // 거부된 요청은 다음 가능 시각을 뒤로 미루지 않는다.
        assertEquals(state, decision.nextState());
    }

    @Test
    @DisplayName("정확히 다음 가능 시각이 되면 허용한다")
    void allowsExactlyOnTime() {
        LeakyBucketState state = new LeakyBucketState(START.plusMillis(50));

        assertTrue(algorithm.decide(state, START.plusMillis(50)).allowed());
    }

    @Test
    @DisplayName("오래 쉬어도 한꺼번에 통과시키지 않는다")
    void neverBursts() {
        Instant later = START.plusSeconds(10);

        Decision<LeakyBucketState> first =
                algorithm.decide(new LeakyBucketState(START), later);
        Decision<LeakyBucketState> second =
                algorithm.decide(first.nextState(), later);

        assertTrue(first.allowed());
        assertFalse(second.allowed());
    }

    @Test
    @DisplayName("null은 받자마자 거부한다")
    void rejectsNull() {
        LeakyBucketState state = new LeakyBucketState(START);

        assertThrows(NullPointerException.class, () -> new LeakyBucket(null));
        assertThrows(NullPointerException.class, () -> new LeakyBucketState(null));
        assertThrows(NullPointerException.class, () -> state.isOpen(null));
        assertThrows(NullPointerException.class, () -> algorithm.initialState(null));
        assertThrows(NullPointerException.class, () -> algorithm.decide(null, START));
        assertThrows(NullPointerException.class, () -> algorithm.decide(state, null));
    }
}