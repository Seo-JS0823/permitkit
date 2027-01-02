package io.github.seojs0823.permitkit.spring.boot;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Duration;
import java.util.UUID;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.boot.autoconfigure.EnableAutoConfiguration;
import org.springframework.boot.test.context.FilteredClassLoader;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.data.redis.connection.lettuce.LettuceConnectionFactory;

import io.github.seojs0823.permitkit.RateLimitStore;
import io.github.seojs0823.permitkit.RateLimitType;
import io.github.seojs0823.permitkit.redis.RedisRateLimitStore;
import io.github.seojs0823.permitkit.spring.RateLimit;
import io.github.seojs0823.permitkit.spring.RateLimitConfigurationException;
import io.github.seojs0823.permitkit.spring.RateLimitExceededException;
import io.lettuce.core.RedisClient;

/**
 * Redis 모듈이 있을 때의 {@link PermitKitAutoConfiguration}에 대한 테스트.
 */
class PermitKitRedisTest {

    public static class PostService {

        @RateLimit(name = "post", key = "#p0", permits = 1, period = "1m", type = RateLimitType.FIXED_WINDOW)
        public String create(String userId) {
            return "created by " + userId;
        }
    }

    @Configuration
    @EnableAutoConfiguration
    static class UserApp {

        @Bean
        PostService postService() {
            return new PostService();
        }
    }

    @Configuration
    static class RedisConfig {

        @Bean(destroyMethod = "shutdown")
        RedisClient redisClient() {
            return RedisClient.create("redis://localhost:6399");
        }
    }

    @Configuration
    static class UserStoreConfig {

        @Bean
        RateLimitStore userStore() {
            return new EmptyStore();
        }
    }

    /** 아무것도 기억하지 않는 사용자의 저장소. */
    static class EmptyStore implements RateLimitStore {

        @Override
        public Snapshot read(String key) {
            return new Snapshot(null, null);
        }

        @Override
        public boolean compareAndSet(String key, byte[] expected, byte[] next, Duration timeToLive) {
            return true;
        }
    }

    private final ApplicationContextRunner app =
            new ApplicationContextRunner().withUserConfiguration(UserApp.class);

    @Test
    @DisplayName("Redis 모듈이 있으면 여러 앱이 한도를 함께 쓴다")
    void sharesLimitThroughRedis() {
        String userId = UUID.randomUUID().toString(); // 이전 실행과 섞이지 않게 매번 새 키를 쓴다.
        ApplicationContextRunner redisApp = app.withUserConfiguration(RedisConfig.class);

        redisApp.run(first -> redisApp.run(second -> {
            assertThat(first.getBean(PostService.class).create(userId)).isEqualTo("created by " + userId);
            assertThatThrownBy(() -> second.getBean(PostService.class).create(userId))
                    .isInstanceOf(RateLimitExceededException.class);
        }));
    }

    @Test
    @DisplayName("사용자가 등록한 저장소가 있으면 Redis를 쓰지 않는다")
    void prefersUserStore() {
        app.withUserConfiguration(UserStoreConfig.class).run(context -> assertThat(context)
                .hasNotFailed()
                .doesNotHaveBean(RestartableRedisStore.class));
    }

    @Test
    @DisplayName("RedisClient 빈이 없으면 메모리로 넘어가지 않고 시작을 멈춘다")
    void requiresRedisClient() {
    		app.withClassLoader(new FilteredClassLoader(LettuceConnectionFactory.class))
    						.run(context -> assertThat(context).getFailure()
    								.hasRootCauseInstanceOf(RateLimitConfigurationException.class));
    }

    @Test
    @DisplayName("permitkit.store=memory이면 Redis 모듈이 있어도 메모리를 쓴다")
    void usesMemoryWhenConfigured() {
        app.withPropertyValues("permitkit.store=memory").run(context -> assertThat(context)
                .hasNotFailed()
                .doesNotHaveBean(RateLimitStore.class));
    }

    @Test
    @DisplayName("Redis 모듈이 없으면 메모리를 쓴다")
    void usesMemoryWithoutRedisModule() {
        app.withClassLoader(new FilteredClassLoader(RedisRateLimitStore.class))
                .run(context -> assertThat(context)
                        .hasNotFailed()
                        .doesNotHaveBean(RateLimitStore.class));
    }
}