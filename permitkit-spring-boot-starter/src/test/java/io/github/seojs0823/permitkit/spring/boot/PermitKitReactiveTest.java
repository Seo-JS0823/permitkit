package io.github.seojs0823.permitkit.spring.boot;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.concurrent.CompletableFuture;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.boot.autoconfigure.EnableAutoConfiguration;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.annotation.Configuration;

import io.github.seojs0823.permitkit.spring.RateLimit;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

/**
 * 나중에 실행되는 값을 돌려주는 메서드에 대한 테스트.
 */
class PermitKitReactiveTest {

    static class MonoService {

        @RateLimit(name = "post", permits = 1, period = "1m")
        public Mono<String> create() {
            return Mono.just("created");
        }
    }

    static class FluxService {

        @RateLimit(name = "post", permits = 1, period = "1m")
        public Flux<String> create() {
            return Flux.just("created");
        }
    }

    static class FutureService {

        @RateLimit(name = "post", permits = 1, period = "1m")
        public CompletableFuture<String> create() {
            return CompletableFuture.completedFuture("created");
        }
    }

    @Configuration
    @EnableAutoConfiguration
    static class UserApp {
    }

    private final ApplicationContextRunner app =
            new ApplicationContextRunner().withUserConfiguration(UserApp.class)
                    .withPropertyValues("permitkit.store=memory");

    @Test
    @DisplayName("Mono나 Flux를 돌려주는 메서드에 붙이면 시작을 멈춘다")
    void rejectsReactiveMethod() {
        app.withBean(MonoService.class).run(context -> assertThat(context).getFailure()
                .hasMessageContaining("MonoService.create"));
        app.withBean(FluxService.class).run(context -> assertThat(context).getFailure()
                .hasMessageContaining("FluxService.create"));
    }

    @Test
    @DisplayName("부르는 순간 실행되는 CompletableFuture는 허용한다")
    void acceptsFuture() {
        app.withBean(FutureService.class).run(context -> assertThat(context).hasNotFailed());
    }
}