package io.github.seojs0823.permitkit.internal;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Duration;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import io.github.seojs0823.permitkit.Limit;
import io.github.seojs0823.permitkit.RateLimitResult;
import io.github.seojs0823.permitkit.RateLimiter;

/**
 * 최대 대기 시간을 지정한 요청의 대기와 재시도를 검증한다.
 *
 * <p>{@link FakeTime}으로 시간을 제어하므로, 실제로 기다리지 않고 대기한 시간을 정확히
 * 확인한다.
 */
class DefaultRateLimiterWaitTest {

    // 5초에 1번
    private static final Limit LIMIT = Limit.fixedWindow(1, Duration.ofSeconds(5));

    private final FakeTime time = new FakeTime();
    // 대기한 만큼 시계도 흐르도록 시계와 대기 방법에 같은 객체를 전달한다.
    private final RateLimiter limiter = new DefaultRateLimiter(LIMIT, time, time);

    @Test
    @DisplayName("기다리면 되는 요청은 기다렸다가 허용한다")
    void waitsThenAllows() throws InterruptedException {
        limiter.tryAcquire("userA");

        RateLimitResult result = limiter.tryAcquire("userA", Duration.ofSeconds(5));

        assertTrue(result.isAllowed());
        assertEquals(Duration.ofSeconds(5), time.slept());
    }

    @Test
    @DisplayName("기다려도 소용없으면 기다리지 않고 바로 거부한다")
    void rejectsImmediatelyWhenWaitIsTooLong() throws InterruptedException {
        limiter.tryAcquire("userA");

        RateLimitResult result = limiter.tryAcquire("userA", Duration.ofSeconds(2));

        assertFalse(result.isAllowed());
        assertEquals(Duration.ofSeconds(5), result.retryAfter());
        assertEquals(Duration.ZERO, time.slept());
    }

    @Test
    @DisplayName("기다린 사이 자리를 빼앗기면 남은 시간만큼만 더 기다린다")
    void countsTimeAlreadyWaited() throws InterruptedException {
        // 첫 번째로 기다리는 동안 다른 요청이 자리를 가로채게 만든다.
        RateLimiter[] holder = new RateLimiter[1];
        boolean[] stolen = {false};
        Sleeper stealingSleeper = duration -> {
            time.sleep(duration);
            if (!stolen[0]) {
                stolen[0] = true;
                holder[0].tryAcquire("userA");
            }
        };
        holder[0] = new DefaultRateLimiter(LIMIT, time, stealingSleeper);
        holder[0].tryAcquire("userA");

        RateLimitResult result = holder[0].tryAcquire("userA", Duration.ofSeconds(7));

        // 7초 중 5초를 썼다. 남은 2초로는 5초를 더 기다릴 수 없다.
        assertFalse(result.isAllowed());
        assertEquals(Duration.ofSeconds(5), time.slept());
    }

    @Test
    @DisplayName("기다리는 중에 인터럽트를 받으면 멈춘다")
    void stopsWhenInterrupted() {
        // FakeTime은 인터럽트에 반응하지 않으므로 실제 Thread.sleep을 사용한다.
        RateLimiter realLimiter = new DefaultRateLimiter(LIMIT, time);
        realLimiter.tryAcquire("userA");

        // 미리 인터럽트해 두면 sleep이 기다리지 않고 바로 예외를 던진다.
        Thread.currentThread().interrupt();

        assertThrows(InterruptedException.class,
                () -> realLimiter.tryAcquire("userA", Duration.ofSeconds(5)));
    }

    @Test
    @DisplayName("null과 음수 대기 시간은 거부한다")
    void rejectsInvalidInput() {
        Duration oneSecond = Duration.ofSeconds(1);

        assertThrows(NullPointerException.class, () -> limiter.tryAcquire(null, oneSecond));
        assertThrows(NullPointerException.class, () -> limiter.tryAcquire("userA", null));
        assertThrows(IllegalArgumentException.class, () -> limiter.tryAcquire("", oneSecond));
        assertThrows(IllegalArgumentException.class,
                () -> limiter.tryAcquire("userA", Duration.ofSeconds(-1)));
        assertThrows(NullPointerException.class, () -> new DefaultRateLimiter(LIMIT, time, null));
    }
    
    @Test
    @DisplayName("키 없는 요청도 기다렸다가 허용한다")
    void waitsWithoutKey() throws InterruptedException {
    	limiter.tryAcquire();
    	
    	RateLimitResult result = limiter.tryAcquire(Duration.ofSeconds(5));
    	
    	assertTrue(result.isAllowed());
    	assertEquals(Duration.ofSeconds(5), time.slept());
    }
}