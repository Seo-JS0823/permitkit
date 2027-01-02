package io.github.seojs0823.permitkit.spring.boot;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.UUID;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.boot.autoconfigure.EnableAutoConfiguration;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import io.github.seojs0823.permitkit.RateLimitType;
import io.github.seojs0823.permitkit.redis.RedisRateLimitStore;
import io.github.seojs0823.permitkit.spring.RateLimit;
import io.github.seojs0823.permitkit.spring.RateLimitConfigurationException;
import io.github.seojs0823.permitkit.spring.RateLimitExceededException;
import io.lettuce.core.RedisClient;

/**
 * Spring Boot의 Redis 설정을 {@link PermitKitAutoConfiguration}이 함께 쓰는지에 대한 테스트.
 */
class PermitKitSpringDataRedisTest {

    static class PostService {

        @RateLimit(name = "post", key = "#p0", permits = 1, period = "1m", type = RateLimitType.FIXED_WINDOW)
        public String create(String userId) {
            return "created by " + userId;
        }
    }

    /** Redis에 대한 코드가 하나도 없는 사용자의 앱. */
    @Configuration
    @EnableAutoConfiguration
    static class UserApp {

        @Bean
        PostService postService() {
            return new PostService();
        }
    }

    @Configuration
    static class RedisClientConfig {

        @Bean(destroyMethod = "shutdown")
        RedisClient redisClient() {
            return RedisClient.create("redis://localhost:6399");
        }
    }

    private final ApplicationContextRunner app =
            new ApplicationContextRunner().withUserConfiguration(UserApp.class);

    @Test
    @DisplayName("spring.data.redis에 적은 Redis를 그대로 쓴다")
    void usesSpringDataRedisSettings() {
        String userId = UUID.randomUUID().toString();
        ApplicationContextRunner redisApp = app.withPropertyValues("spring.data.redis.port=6399");

        redisApp.run(first -> redisApp.run(second -> {
            assertThat(first.getBean(PostService.class).create(userId)).isEqualTo("created by " + userId);
            assertThatThrownBy(() -> second.getBean(PostService.class).create(userId))
                    .isInstanceOf(RateLimitExceededException.class);
        }));
    }

    @Test
    @DisplayName("사용자가 등록한 RedisClient가 있으면 그것을 먼저 쓴다")
    void prefersRedisClientBean() {
        app.withUserConfiguration(RedisClientConfig.class)
                .withPropertyValues("spring.data.redis.port=1") // 아무것도 없는 주소
                .run(context -> assertThat(context)
                        .hasNotFailed()
                        .hasSingleBean(RestartableRedisStore.class));
    }

    @Test
    @DisplayName("Redis Cluster이면 이유를 알리고 시작을 멈춘다")
    void rejectsCluster() {
        app.withPropertyValues("spring.data.redis.cluster.nodes=localhost:6399")
                .run(context -> assertThat(context).getFailure()
                        .hasRootCauseInstanceOf(RateLimitConfigurationException.class));
    }
}