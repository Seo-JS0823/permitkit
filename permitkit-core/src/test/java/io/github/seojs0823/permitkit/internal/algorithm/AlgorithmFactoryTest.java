package io.github.seojs0823.permitkit.internal.algorithm;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Duration;
import java.time.Instant;
import java.time.InstantSource;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import io.github.seojs0823.permitkit.Limit;
import io.github.seojs0823.permitkit.internal.MemoryExecutor;

/**
 * {@link AlgorithmFactory}가 한도의 종류에 맞는 구현체를 선택하는지 검증한다.
 */
class AlgorithmFactoryTest {

    private static final Duration ONE_MINUTE = Duration.ofMinutes(1);

    @Test
    @DisplayName("한도의 종류에 맞는 알고리즘을 만든다")
    void createsMatchingAlgorithm() {
        assertInstanceOf(FixedWindow.class,
                AlgorithmFactory.create(Limit.fixedWindow(1, ONE_MINUTE)));
        assertInstanceOf(TokenBucket.class,
                AlgorithmFactory.create(Limit.tokenBucket(1, ONE_MINUTE)));
    }

    @Test
    @DisplayName("만든 알고리즘을 실행기에 바로 끼워 쓴다")
    void worksWithExecutor() {
        InstantSource clock = InstantSource.fixed(Instant.parse("2026-01-01T00:00:00Z"));
        MemoryExecutor<?> executor = new MemoryExecutor<>(
                AlgorithmFactory.create(Limit.tokenBucket(1, ONE_MINUTE)), clock);

        assertTrue(executor.execute("userA").allowed());
        assertFalse(executor.execute("userA").allowed());
    }
}