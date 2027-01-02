package io.github.seojs0823.permitkit.spring.boot;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.UUID;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.boot.autoconfigure.EnableAutoConfiguration;
import org.springframework.boot.test.context.FilteredClassLoader;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import io.github.seojs0823.permitkit.RateLimitType;
import io.github.seojs0823.permitkit.redis.RedisRateLimitStore;
import io.github.seojs0823.permitkit.spring.RateLimit;
import io.github.seojs0823.permitkit.spring.RateLimitConfigurationException;
import io.github.seojs0823.permitkit.spring.RateLimitExceededException;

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
                        .hasSingleBean(RestartableRedisStore.class));
    }
    
    static class PostService {
	
	      @RateLimit(name = "post", key = "#p0", permits = 1, period = "1m", type = RateLimitType.FIXED_WINDOW)
	      public String create(String userId) {
	          return "created by " + userId;
	      }
	  }
	
	  @Configuration
	  static class PostConfig {
	
	      @Bean
	      PostService postService() {
	          return new PostService();
	      }
	  }
	
	  @Test
	  @DisplayName("접두사가 다른 두 앱은 Redis를 함께 써도 한도를 따로 센다")
	  void separatesAppsByKeyPrefix() {
	      String userId = UUID.randomUUID().toString();
	      ApplicationContextRunner redisApp = app.withUserConfiguration(PostConfig.class)
	              .withPropertyValues("spring.data.redis.port=6399");
	
	      redisApp.withPropertyValues("permitkit.key-prefix=shop").run(shop ->
	              redisApp.withPropertyValues("permitkit.key-prefix=blog").run(blog -> {
	                  PostService shopPosts = shop.getBean(PostService.class);
	                  PostService blogPosts = blog.getBean(PostService.class);
	
	                  assertThat(shopPosts.create(userId)).isEqualTo("created by " + userId);
	                  assertThat(blogPosts.create(userId)).isEqualTo("created by " + userId);
	                  assertThatThrownBy(() -> shopPosts.create(userId))
	                          .isInstanceOf(RateLimitExceededException.class);
	              }));
	  }
	
	  @Test
	  @DisplayName("저장소 이름이 비어 있으면 시작을 멈춘다")
	  void rejectsEmptyStore() {
	      app.withPropertyValues("permitkit.store=")
	              .run(context -> assertThat(context).getFailure()
	                      .rootCause()
	                      .isInstanceOf(RateLimitConfigurationException.class)
	                      .hasMessageContaining("memory or redis"));
	  }
}