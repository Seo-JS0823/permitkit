package io.github.seojs0823.permitkit.spring.boot;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.boot.autoconfigure.EnableAutoConfiguration;
import org.springframework.boot.test.context.FilteredClassLoader;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.annotation.Configuration;

import io.github.seojs0823.permitkit.redis.RedisRateLimitStore;
import io.github.seojs0823.permitkit.spring.RateLimitConfigurationException;

/**
 * {@link PermitKitProperties}에 대한 테스트.
 */
class PermitKitPropertiesTest {

    @Configuration
    @EnableAutoConfiguration
    static class UserApp {
    }

    private final ApplicationContextRunner app =
            new ApplicationContextRunner().withUserConfiguration(UserApp.class);

    @Test
    @DisplayName("저장소 이름에 오타가 있으면 시작을 멈춘다")
    void rejectsUnknownStore() {
        app.withPropertyValues("permitkit.store=reddis")
                .run(context -> assertThat(context).getFailure()
                        .rootCause()
                        .hasMessageContaining("reddis"));
    }

    @Test
    @DisplayName("redis라고 적었는데 Redis 모듈이 없으면 시작을 멈춘다")
    void requiresRedisModule() {
        app.withPropertyValues("permitkit.store=redis")
                .withClassLoader(new FilteredClassLoader(RedisRateLimitStore.class))
                .run(context -> assertThat(context).getFailure()
                        .rootCause()
                        .isInstanceOf(RateLimitConfigurationException.class)
                        .hasMessageContaining("permitkit-redis"));
    }

    @Test
    @DisplayName("저장소 이름은 대문자로 적어도 된다")
    void ignoresCase() {
        app.withPropertyValues("permitkit.store=REDIS", "spring.data.redis.port=6399")
                .run(context -> assertThat(context)
                        .hasNotFailed()
                        .hasSingleBean(RedisRateLimitStore.class));
    }
}