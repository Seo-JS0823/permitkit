package io.github.seojs0823.permitkit.spring.boot;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.boot.autoconfigure.EnableAutoConfiguration;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.boot.test.context.runner.WebApplicationContextRunner;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import io.github.seojs0823.permitkit.RateLimitType;
import io.github.seojs0823.permitkit.spring.RateLimit;
import io.github.seojs0823.permitkit.spring.RateLimitExceededException;
import io.github.seojs0823.permitkit.spring.internal.RateLimitExceptionHandler;

/**
 * {@link PermitKitAutoConfiguration}에 대한 테스트.
 */
class PermitKitAutoConfigurationTest {

    static class PostService {

        @RateLimit(name = "post", permits = 1, period = "1m", type = RateLimitType.FIXED_WINDOW)
        public String create() {
            return "created";
        }
    }

    /** 사용자의 앱. permitkit에 대한 설정이 하나도 없다. */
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
            		.withPropertyValues("permitkit.store=memory");
    private final WebApplicationContextRunner webApp =
            new WebApplicationContextRunner().withUserConfiguration(UserApp.class)
            		.withPropertyValues("permitkit.store=memory");

    @Test
    @DisplayName("의존성만 추가해도 한도를 적용한다")
    void limitsWithoutConfiguration() {
        app.run(context -> {
            PostService service = context.getBean(PostService.class);

            assertThat(service.create()).isEqualTo("created");
            assertThatThrownBy(service::create).isInstanceOf(RateLimitExceededException.class);
        });
    }

    @Test
    @DisplayName("permitkit.enabled=false이면 제한하지 않는다")
    void disablesEverything() {
        app.withPropertyValues("permitkit.enabled=false").run(context -> {
            PostService service = context.getBean(PostService.class);

            assertThat(service.create()).isEqualTo("created");
            assertThat(service.create()).isEqualTo("created");
        });
    }

    @Test
    @DisplayName("예외 처리기는 기본으로 꺼져 있다")
    void doesNotRegisterHandlerByDefault() {
        webApp.run(context -> assertThat(context).doesNotHaveBean(RateLimitExceptionHandler.class));
    }

    @Test
    @DisplayName("웹 앱에서 직접 켜면 예외 처리기를 등록한다")
    void registersHandlerWhenEnabled() {
        webApp.withPropertyValues("permitkit.web.exception-handler.enabled=true")
                .run(context -> assertThat(context).hasSingleBean(RateLimitExceptionHandler.class));
    }

    @Test
    @DisplayName("웹 앱이 아니면 켜도 예외 처리기를 등록하지 않는다")
    void ignoresHandlerWithoutWeb() {
        app.withPropertyValues("permitkit.web.exception-handler.enabled=true")
                .run(context -> assertThat(context).doesNotHaveBean(RateLimitExceptionHandler.class));
    }
}