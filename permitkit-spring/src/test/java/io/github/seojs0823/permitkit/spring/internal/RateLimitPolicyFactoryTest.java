package io.github.seojs0823.permitkit.spring.internal;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.lang.reflect.Method;
import java.time.Duration;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import io.github.seojs0823.permitkit.Limit;
import io.github.seojs0823.permitkit.RateLimitPolicy;
import io.github.seojs0823.permitkit.RateLimitType;
import io.github.seojs0823.permitkit.spring.RateLimit;
import io.github.seojs0823.permitkit.spring.RateLimitConfigurationException;

/**
 * {@link RateLimitPolicyFactory}에 대한 테스트.
 */
class RateLimitPolicyFactoryTest {

    static class Samples {

        @RateLimit(name = "post", permits = 300, period = "1m")
        void defaultType() {
        }

        @RateLimit(name = "post", permits = 5, period = "1s", type = RateLimitType.FIXED_WINDOW)
        void fixedWindow() {
        }

        @RateLimit(name = "post", permits = 5, period = "1s", type = RateLimitType.SLIDING_WINDOW_LOG)
        void slidingWindowLog() {
        }

        @RateLimit(name = "post", permits = 5, period = "1s", type = RateLimitType.LEAKY_BUCKET)
        void leakyBucket() {
        }

        @RateLimit(name = "post", permits = 300, period = "1분")
        void wrongPeriod() {
        }

        @RateLimit(name = "post", period = "1m")
        void missingPermits() {
        }
    }

    private final RateLimitPolicyFactory factory = new RateLimitPolicyFactory();

    @Test
    @DisplayName("type을 쓰지 않으면 토큰 버킷 정책을 만든다")
    void createsTokenBucketByDefault() {
        assertEquals(
                RateLimitPolicy.of("post", Limit.tokenBucket(300, Duration.ofMinutes(1))),
                create("defaultType"));
    }

    @Test
    @DisplayName("type에 적은 알고리즘으로 정책을 만든다")
    void createsEveryType() {
        Duration second = Duration.ofSeconds(1);

        assertEquals(RateLimitPolicy.of("post", Limit.fixedWindow(5, second)), create("fixedWindow"));
        assertEquals(RateLimitPolicy.of("post", Limit.slidingWindowLog(5, second)), create("slidingWindowLog"));
        assertEquals(RateLimitPolicy.of("post", Limit.leakyBucket(5, second)), create("leakyBucket"));
    }

    @Test
    @DisplayName("값이 잘못되면 어느 메서드인지 알려 준다")
    void reportsLocation() {
        RateLimitConfigurationException wrongPeriod =
                assertThrows(RateLimitConfigurationException.class, () -> create("wrongPeriod"));
        RateLimitConfigurationException missingPermits =
                assertThrows(RateLimitConfigurationException.class, () -> create("missingPermits"));

        assertTrue(wrongPeriod.getMessage().contains("Samples.wrongPeriod"));
        assertTrue(missingPermits.getMessage().contains("Samples.missingPermits"));
    }

    private RateLimitPolicy create(String methodName) {
        try {
            Method method = Samples.class.getDeclaredMethod(methodName);
            return factory.create(method, method.getAnnotation(RateLimit.class));
        } catch (NoSuchMethodException e) {
            throw new AssertionError(e);
        }
    }
}