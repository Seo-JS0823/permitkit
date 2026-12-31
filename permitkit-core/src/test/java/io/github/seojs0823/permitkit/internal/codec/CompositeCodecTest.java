package io.github.seojs0823.permitkit.internal.codec;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.nio.ByteBuffer;
import java.time.Duration;
import java.time.Instant;
import java.util.Arrays;
import java.util.List;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import io.github.seojs0823.permitkit.Limit;
import io.github.seojs0823.permitkit.internal.algorithm.CompositeState;
import io.github.seojs0823.permitkit.internal.algorithm.FixedWindowState;
import io.github.seojs0823.permitkit.internal.algorithm.LeakyBucketState;
import io.github.seojs0823.permitkit.internal.algorithm.SlidingWindowLogState;
import io.github.seojs0823.permitkit.internal.algorithm.TokenBucketState;

/**
 * {@link CompositeCodec}과 {@link StateCodecFactory}에 대한 테스트.
 */
class CompositeCodecTest {

    private static final Instant TIME = Instant.parse("2026-01-01T00:00:00.123456789Z");
    private static final Duration ONE_MINUTE = Duration.ofMinutes(1);

    // 형식 버전 1바이트 바로 뒤에 첫 번째 상태의 길이가 있다.
    private static final int FIRST_LENGTH_INDEX = 1;

    private final CompositeCodec codec = new CompositeCodec(
            List.of(new FixedWindowCodec(), new LeakyBucketCodec()));
    private final CompositeState state = new CompositeState(
            List.of(new FixedWindowState(TIME, 7), new LeakyBucketState(TIME)));

    @Test
    @DisplayName("길이가 다른 네 알고리즘의 상태를 묶어도 되돌릴 수 있다")
    void roundTripsAllAlgorithms() {
        List<Limit> limits = List.of(
                Limit.slidingWindowLog(5, ONE_MINUTE),
                Limit.fixedWindow(5, ONE_MINUTE),
                Limit.leakyBucket(5, ONE_MINUTE),
                Limit.tokenBucket(5, ONE_MINUTE));
        CompositeState mixed = new CompositeState(List.of(
                new SlidingWindowLogState(List.of(TIME, TIME.plusSeconds(1))),
                new FixedWindowState(TIME, 2),
                new LeakyBucketState(TIME),
                new TokenBucketState(3, TIME)));
        StateCodec<CompositeState> mixedCodec = StateCodecFactory.createAll(limits);

        assertEquals(mixed, mixedCodec.decode(mixedCodec.encode(mixed)));
    }

    @Test
    @DisplayName("상태마다 길이를 먼저 기록한다")
    void writesLengthBeforeEachState() {
        CompositeCodec single = new CompositeCodec(List.of(new LeakyBucketCodec()));
        CompositeState one = new CompositeState(
                List.of(new LeakyBucketState(Instant.ofEpochSecond(1, 2))));

        assertArrayEquals(new byte[] {
                1,                      // 묶음의 형식 버전
                0, 0, 0, 13,            // 리키 버킷 상태의 길이
                1,                      // 리키 버킷의 형식 버전
                0, 0, 0, 0, 0, 0, 0, 1, // 초
                0, 0, 0, 2              // 나노초
        }, single.encode(one));
    }

    @Test
    @DisplayName("길이가 음수이거나 남은 바이트보다 크면 거부한다")
    void rejectsInvalidLength() {
        byte[] negative = codec.encode(state);
        ByteBuffer.wrap(negative).putInt(FIRST_LENGTH_INDEX, -1);
        byte[] tooLong = codec.encode(state);
        ByteBuffer.wrap(tooLong).putInt(FIRST_LENGTH_INDEX, 1_000);

        assertThrows(IllegalArgumentException.class, () -> codec.decode(negative));
        assertThrows(IllegalArgumentException.class, () -> codec.decode(tooLong));
    }

    @Test
    @DisplayName("바이트가 모자라거나 남으면 거부한다")
    void rejectsWrongSize() {
        byte[] valid = codec.encode(state);
        byte[] onlyVersion = Arrays.copyOf(valid, 1);
        byte[] trailing = Arrays.copyOf(valid, valid.length + 1);

        assertThrows(IllegalArgumentException.class, () -> codec.decode(onlyVersion));
        assertThrows(IllegalArgumentException.class, () -> codec.decode(trailing));
    }

    @Test
    @DisplayName("상태와 코덱의 개수가 다르면 거부한다")
    void rejectsDifferentCount() {
        CompositeState one = new CompositeState(List.of(new FixedWindowState(TIME, 7)));

        assertThrows(IllegalArgumentException.class, () -> codec.encode(one));
    }

    @Test
    @DisplayName("null과 빈 목록은 거부한다")
    void rejectsInvalidInput() {
        assertThrows(NullPointerException.class, () -> new CompositeCodec(null));
        assertThrows(IllegalArgumentException.class, () -> new CompositeCodec(List.of()));
        assertThrows(NullPointerException.class, () -> codec.encode(null));
        assertThrows(NullPointerException.class, () -> codec.decode(null));
        assertThrows(NullPointerException.class, () -> StateCodecFactory.create(null));
        assertThrows(NullPointerException.class, () -> StateCodecFactory.createAll(null));
    }
}