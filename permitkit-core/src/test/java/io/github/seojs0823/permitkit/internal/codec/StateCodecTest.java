package io.github.seojs0823.permitkit.internal.codec;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.time.Instant;
import java.util.Arrays;
import java.util.List;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import io.github.seojs0823.permitkit.internal.algorithm.FixedWindowState;
import io.github.seojs0823.permitkit.internal.algorithm.LeakyBucketState;
import io.github.seojs0823.permitkit.internal.algorithm.SlidingWindowLogState;
import io.github.seojs0823.permitkit.internal.algorithm.TokenBucketState;

/**
 * 네 알고리즘의 {@link StateCodec}에 대한 테스트.
 *
 * <p>왕복 변환은 쓰기와 읽기의 순서가 똑같이 틀려도 통과한다. 저장 형식이 의도와
 * 같은지는 기대하는 바이트를 직접 적어 따로 검증한다.
 */
class StateCodecTest {

    // 나노초까지 있는 시각. 1초보다 작은 시간이 사라지지 않는지 함께 확인한다.
    private static final Instant TIME = Instant.parse("2026-01-01T00:00:00.123456789Z");

    @Test
    @DisplayName("고정 윈도우: 바꿨다가 되돌리면 원래 상태와 같다")
    void fixedWindow() {
        assertRoundTrip(new FixedWindowCodec(), new FixedWindowState(TIME, 7));
    }

    @Test
    @DisplayName("토큰 버킷: 바꿨다가 되돌리면 원래 상태와 같다")
    void tokenBucket() {
        assertRoundTrip(new TokenBucketCodec(), new TokenBucketState(7, TIME));
    }

    @Test
    @DisplayName("리키 버킷: 바꿨다가 되돌리면 원래 상태와 같다")
    void leakyBucket() {
        assertRoundTrip(new LeakyBucketCodec(), new LeakyBucketState(TIME));
    }

    @Test
    @DisplayName("슬라이딩 윈도우 로그: 기록이 없거나 여러 개여도 되돌릴 수 있다")
    void slidingWindowLog() {
        SlidingWindowLogCodec codec = new SlidingWindowLogCodec();

        assertRoundTrip(codec, new SlidingWindowLogState(List.of()));
        assertRoundTrip(codec, new SlidingWindowLogState(
                List.of(TIME, TIME.plusSeconds(1), TIME.plusSeconds(2))));
    }

    @Test
    @DisplayName("정해진 순서와 크기로 기록한다")
    void writesExactFormat() {
        Instant time = Instant.ofEpochSecond(1, 2);

        assertArrayEquals(new byte[] {
                1,                      // 형식 버전
                0, 0, 0, 0, 0, 0, 0, 1, // 초
                0, 0, 0, 2,             // 나노초
                0, 0, 0, 0, 0, 0, 0, 3  // 사용량
        }, new FixedWindowCodec().encode(new FixedWindowState(time, 3)));

        assertArrayEquals(new byte[] {
                1,                      // 형식 버전
                0, 0, 0, 0, 0, 0, 0, 3, // 토큰 수
                0, 0, 0, 0, 0, 0, 0, 1, // 초
                0, 0, 0, 2              // 나노초
        }, new TokenBucketCodec().encode(new TokenBucketState(3, time)));
    }

    @Test
    @DisplayName("모르는 버전이거나 길이가 맞지 않으면 거부한다")
    void rejectsUnknownFormat() {
        FixedWindowCodec codec = new FixedWindowCodec();
        byte[] valid = codec.encode(new FixedWindowState(TIME, 7));
        byte[] unknownVersion = valid.clone();
        unknownVersion[0] = 99;
        byte[] truncated = Arrays.copyOf(valid, valid.length - 1);

        assertThrows(IllegalArgumentException.class, () -> codec.decode(unknownVersion));
        assertThrows(IllegalArgumentException.class, () -> codec.decode(truncated));
        assertThrows(IllegalArgumentException.class, () -> codec.decode(new byte[0]));
        assertThrows(IllegalArgumentException.class,
                () -> new SlidingWindowLogCodec().decode(new byte[] {1, 0}));
    }

    @Test
    @DisplayName("null은 받자마자 거부한다")
    void rejectsNull() {
        for (StateCodec<?> codec : List.of(new FixedWindowCodec(), new TokenBucketCodec(),
                new LeakyBucketCodec(), new SlidingWindowLogCodec())) {
            assertThrows(NullPointerException.class, () -> codec.encode(null));
            assertThrows(NullPointerException.class, () -> codec.decode(null));
        }
    }

    private static <S> void assertRoundTrip(StateCodec<S> codec, S state) {
        assertEquals(state, codec.decode(codec.encode(state)));
    }
}