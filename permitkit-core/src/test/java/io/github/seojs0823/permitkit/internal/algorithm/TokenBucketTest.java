package io.github.seojs0823.permitkit.internal.algorithm;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Duration;
import java.time.Instant;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import io.github.seojs0823.permitkit.Limit;

/**
 * {@link TokenBucket}의 판정과 다음 상태를 검증한다.
 *
 * <p>알고리즘이 시계를 읽지 않으므로 상태와 시각을 직접 전달하여 경계를 확인한다.
 */
class TokenBucketTest {

    private static final Instant START = Instant.parse("2026-01-01T00:00:00Z");

    // 버킷 크기는 2, 1분에 2개 = 30초에 1개씩 채워진다.
    private final TokenBucket algorithm =
            new TokenBucket(Limit.tokenBucket(2, Duration.ofMinutes(1)));

    @Test
    @DisplayName("토큰이 있으면 허용하고 1개를 꺼낸다")
    void allowsWhenTokenExists() {
        Decision<TokenBucketState> decision =
                algorithm.decide(algorithm.initialState(START), START);

        assertTrue(decision.allowed());
        assertEquals(new TokenBucketState(1, START), decision.nextState());
    }

    @Test
    @DisplayName("토큰이 없으면 거부하고 다음 토큰까지 남은 시간을 알려 준다")
    void rejectsWhenEmpty() {
        TokenBucketState empty = new TokenBucketState(0, START);

        Decision<TokenBucketState> decision =
                algorithm.decide(empty, START.plusSeconds(20));

        assertFalse(decision.allowed());
        // 30초마다 1개인데 20초가 지났으므로 10초가 남았다.
        assertEquals(Duration.ofSeconds(10), decision.retryAfter());
    }

    @Test
    @DisplayName("채우고 남은 자투리 시간을 잃어버리지 않는다")
    void keepsLeftoverTime() {
        TokenBucketState empty = new TokenBucketState(0, START);

        // 40초 동안 1개가 채워지고 10초가 남는다. 채워진 1개는 바로 꺼내 쓴다.
        Decision<TokenBucketState> decision =
                algorithm.decide(empty, START.plusSeconds(40));

        assertTrue(decision.allowed());
        // 채운 시각은 40초가 아니라 30초다.
        assertEquals(new TokenBucketState(0, START.plusSeconds(30)), decision.nextState());
    }

    @Test
    @DisplayName("오래 쉬어도 버킷 크기보다 많이 쌓이지 않는다")
    void neverOverflows() {
        TokenBucketState empty = new TokenBucketState(0, START);
        Instant later = START.plus(Duration.ofHours(1));

        Decision<TokenBucketState> decision = algorithm.decide(empty, later);

        assertTrue(decision.allowed());
        // 가득 찬 2개에서 1개를 꺼냈다.
        assertEquals(new TokenBucketState(1, later), decision.nextState());
    }
}