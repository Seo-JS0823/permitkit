package io.github.seojs0823.permitkit.spring.boot;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.autoconfigure.EnableAutoConfiguration;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import io.github.seojs0823.permitkit.spring.RateLimit;
import io.github.seojs0823.permitkit.spring.RateLimitConfigurationException;
import io.github.seojs0823.permitkit.spring.RateLimitExceededException;

/**
 * 설정 파일에 적은 정책에 대한 테스트.
 */
@ExtendWith(OutputCaptureExtension.class)
class PermitKitPoliciesTest {

    static class PostService {

        @RateLimit(name = "post", permits = 1, period = "1d")
        public String create() {
            return "created";
        }

        /** 이름만 적고 한도는 설정 파일에 맡긴다. */
        @RateLimit(name = "search")
        public String search() {
            return "found";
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

    private final ApplicationContextRunner app =
            new ApplicationContextRunner().withUserConfiguration(UserApp.class)
                    .withPropertyValues(
                    		"permitkit.store=memory",
                    		"permitkit.policies.search.permits=1",
                    		"permitkit.policies.search.period=1d");

    @Test
    @DisplayName("쓰는 곳이 없는 정책이 있으면 경고를 남긴다")
    void warnsUnusedPolicy(CapturedOutput output) {
    		app.withPropertyValues(
    				"permitkit.policies.psot.permits=1",
    				"permitkit.policies.psot.period=1m").run(context -> {
    						assertThat(context).hasNotFailed();
    						assertThat(output).contains("permitkit.policies.psot is not used");
    						assertThat(output).doesNotContain("permitkit.policies.search is not used");
    				});
    }
    
    @Test
    @DisplayName("설정 파일의 정책이 어노테이션의 정책을 대체한다")
    void replacesAnnotatedPolicy() {
        app.withPropertyValues(
                "permitkit.policies.post.permits=2",
                "permitkit.policies.post.period=1d").run(context -> {
            PostService posts = context.getBean(PostService.class);

            posts.create();
            assertThat(posts.create()).isEqualTo("created");
            assertThatThrownBy(posts::create).isInstanceOf(RateLimitExceededException.class);
        });
    }

    @Test
    @DisplayName("이름만 적은 어노테이션은 설정 파일의 한도를 쓴다")
    void suppliesPolicyForNameOnly() {
        app.withPropertyValues(
                "permitkit.policies.search.type=fixed-window",
                "permitkit.policies.search.permits=1",
                "permitkit.policies.search.period=1d").run(context -> {
            PostService posts = context.getBean(PostService.class);

            assertThat(posts.search()).isEqualTo("found");
            assertThatThrownBy(posts::search).isInstanceOf(RateLimitExceededException.class);
        });
    }

    @Test
    @DisplayName("기간을 빠뜨리면 시작을 멈춘다")
    void requiresPeriod() {
        app.withPropertyValues("permitkit.policies.post.permits=2")
                .run(context -> assertThat(context).getFailure()
                        .rootCause()
                        .isInstanceOf(RateLimitConfigurationException.class)
                        .hasMessageContaining("permitkit.policies.post.period"));
    }

    @Test
    @DisplayName("허용량이 0이면 어느 정책인지 알리고 시작을 멈춘다")
    void rejectsZeroPermits() {
        app.withPropertyValues(
                "permitkit.policies.post.permits=0",
                "permitkit.policies.post.period=1d")
                .run(context -> assertThat(context).getFailure()
                        .hasStackTraceContaining("invalid permitkit.policies.post"));
    }
}