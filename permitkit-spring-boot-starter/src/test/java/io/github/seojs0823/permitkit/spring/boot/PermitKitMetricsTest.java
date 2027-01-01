package io.github.seojs0823.permitkit.spring.boot;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.boot.autoconfigure.EnableAutoConfiguration;
import org.springframework.boot.test.context.FilteredClassLoader;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import io.github.seojs0823.permitkit.spring.RateLimit;
import io.github.seojs0823.permitkit.spring.RateLimitExceededException;
import io.micrometer.core.instrument.MeterRegistry;

/**
 * 판정 결과를 지표로 세는지에 대한 테스트.
 */
class PermitKitMetricsTest {

    static class PostService {

        @RateLimit(name = "post", permits = 2, period = "1d")
        public String create() {
            return "created";
        }
    }

    /** 지표에 대한 코드가 하나도 없는 사용자의 앱. */
    @Configuration
    @EnableAutoConfiguration
    static class UserApp {
    }

    @Configuration
    static class PostConfig {

        @Bean
        PostService postService() {
            return new PostService();
        }
    }

    private final ApplicationContextRunner app =
            new ApplicationContextRunner().withUserConfiguration(UserApp.class)
                    .withPropertyValues("permitkit.store=memory");

    @Test
    @DisplayName("정책과 결과마다 횟수를 센다")
    void countsByPolicyAndOutcome() {
        app.withUserConfiguration(PostConfig.class).run(context -> {
            PostService posts = context.getBean(PostService.class);
            MeterRegistry meters = context.getBean(MeterRegistry.class);

            posts.create();
            posts.create();
            assertThatThrownBy(posts::create).isInstanceOf(RateLimitExceededException.class);

            assertThat(count(meters, "allowed")).isEqualTo(2);
            assertThat(count(meters, "rejected")).isEqualTo(1);
        });
    }

    @Test
    @DisplayName("Micrometer가 없는 앱도 켜진다")
    void startsWithoutMicrometer() {
        app.withClassLoader(new FilteredClassLoader("io.micrometer.core")).run(context ->
                assertThat(context)
                        .hasNotFailed()
                        .doesNotHaveBean("micrometerRateLimitListener"));
    }

    private static double count(MeterRegistry meters, String outcome) {
        return meters.get("permitkit.requests")
                .tags("policy", "post", "outcome", outcome)
                .counter()
                .count();
    }
}