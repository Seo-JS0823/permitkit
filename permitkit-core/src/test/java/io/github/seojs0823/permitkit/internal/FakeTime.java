package io.github.seojs0823.permitkit.internal;

import java.time.Duration;
import java.time.Instant;
import java.time.InstantSource;
import java.util.Objects;

/**
 * 테스트가 직접 제어하는 가짜 시간.
 *
 * <p>{@link InstantSource}와 {@link Sleeper}를 함께 구현하여, 대기하면 실제로 멈추지 않고
 * 시계만 앞으로 옮긴다. 여러 스레드에서 동시에 시간을 옮기는 것은 안전하지 않다.
 */
class FakeTime implements InstantSource, Sleeper {

    private Instant now = Instant.parse("2026-01-01T00:00:00Z");
    private Duration slept = Duration.ZERO;

    @Override
    public Instant instant() {
        return now;
    }

    @Override
    public void sleep(Duration duration) {
        Objects.requireNonNull(duration, "duration");
        now = now.plus(duration);
        slept = slept.plus(duration);
    }

    /**
     * 지금까지 대기한 시간의 합을 반환한다.
     */
    Duration slept() {
        return slept;
    }
}