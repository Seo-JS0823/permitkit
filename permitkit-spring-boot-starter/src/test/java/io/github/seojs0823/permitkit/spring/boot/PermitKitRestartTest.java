package io.github.seojs0823.permitkit.spring.boot;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.net.SocketAddress;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.support.AbstractBeanDefinition;
import org.springframework.boot.autoconfigure.EnableAutoConfiguration;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import io.github.seojs0823.permitkit.RateLimitStore;
import io.github.seojs0823.permitkit.RateLimitType;
import io.github.seojs0823.permitkit.spring.RateLimit;
import io.github.seojs0823.permitkit.spring.RateLimitExceededException;
import io.github.seojs0823.permitkit.spring.RateLimitStoreException;
import io.lettuce.core.RedisChannelHandler;
import io.lettuce.core.RedisClient;
import io.lettuce.core.RedisConnectionStateListener;

/**
 * 앱을 멈췄다가 다시 시작해도 한도를 적용하는지에 대한 테스트.
 * {@code localhost:6399}에 Redis가 떠 있어야 한다.
 */
class PermitKitRestartTest {

    static class PostService {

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
    static class RedisClientConfig {

        @Bean(destroyMethod = "shutdown")
        RedisClient redisClient() {
            return RedisClient.create("redis://localhost:6399");
        }
    }

    private final String usedUser = UUID.randomUUID().toString();
    private final String newUser = UUID.randomUUID().toString();

    private final ApplicationContextRunner app = new ApplicationContextRunner()
            .withUserConfiguration(UserApp.class)
            .withPropertyValues("spring.data.redis.port=6399");

    @Test
    @DisplayName("멈췄다가 다시 시작하면 쓰던 한도를 이어서 적용한다")
    void continuesAfterRestart() {
        app.run(context -> {
            ConfigurableApplicationContext source =
                    context.getSourceApplicationContext(ConfigurableApplicationContext.class);
            context.getBean(PostService.class).create(usedUser);

            source.stop();
            source.start();

            assertContinues(context.getBean(PostService.class));
        });
    }

    @Test
    @DisplayName("Spring이 테스트 사이에 잠시 멈췄다가 이어도 한도를 적용한다")
    void continuesAfterPause() {
        app.run(context -> {
            ConfigurableApplicationContext source =
                    context.getSourceApplicationContext(ConfigurableApplicationContext.class);
            context.getBean(PostService.class).create(usedUser);

            source.pause();
            source.restart();

            assertContinues(context.getBean(PostService.class));
        });
    }

    @Test
    @DisplayName("사용자가 등록한 RedisClient를 써도 다시 시작할 수 있다")
    void continuesWithRedisClientBean() {
        app.withUserConfiguration(RedisClientConfig.class).run(context -> {
            ConfigurableApplicationContext source =
                    context.getSourceApplicationContext(ConfigurableApplicationContext.class);
            context.getBean(PostService.class).create(usedUser);

            source.stop();
            source.start();

            assertContinues(context.getBean(PostService.class));
        });
    }

    @Test
    @DisplayName("멈춰 있는 동안의 요청은 저장소 장애로 처리한다")
    void failsWhileStopped() {
        app.run(context -> {
            context.getSourceApplicationContext(ConfigurableApplicationContext.class).stop();

            assertThatThrownBy(() -> context.getBean(PostService.class).create(newUser))
                    .isInstanceOf(RateLimitStoreException.class)
                    .hasStackTraceContaining("redis store is stopped");
        });
    }

    /** 저장소가 연결된 뒤에 만들어지다가 실패하는 빈. */
    static class BrokenService {

        BrokenService(RateLimitStore store) {
            throw new IllegalStateException("broken");
        }
    }

    /** 연결한 횟수와 아직 열려 있는 연결의 개수를 센다. */
    static class ConnectionCounter implements RedisConnectionStateListener {

        private final AtomicInteger total = new AtomicInteger();
        private final AtomicInteger open = new AtomicInteger();

        @Override
        public void onRedisConnected(RedisChannelHandler<?, ?> connection, SocketAddress address) {
            total.incrementAndGet();
            open.incrementAndGet();
        }

        @Override
        public void onRedisDisconnected(RedisChannelHandler<?, ?> connection) {
            open.decrementAndGet();
        }
    }

    @ParameterizedTest(name = "시작하다 실패 {0}")
    @ValueSource(booleans = {false, true})
    @DisplayName("멈추거나 시작하다 실패하면 연결을 닫는다")
    void closesConnection(boolean failsToStart) throws Exception {
        ConnectionCounter connections = new ConnectionCounter();
        RedisClient client = RedisClient.create("redis://localhost:6399");
        client.addListener(connections);
        try {
            // Spring이 클라이언트를 대신 종료하면 연결도 닫혀 버리므로, 종료하지 않게 한다.
            ApplicationContextRunner clientApp = app.withBean(RedisClient.class, () -> client,
                    definition -> ((AbstractBeanDefinition) definition).setDestroyMethodName(""));
            if (failsToStart) {
                clientApp.withBean(BrokenService.class)
                        .run(context -> assertThat(context).hasFailed());
                assertClosed(connections);
            } else {
                clientApp.run(context -> {
                    context.getSourceApplicationContext(ConfigurableApplicationContext.class).stop();
                    assertClosed(connections);
                });
            }
        } finally {
            client.shutdown();
        }
    }

    private static void assertClosed(ConnectionCounter connections) throws InterruptedException {
        // 끊겼다는 알림은 조금 늦게 올 수 있다.
        for (int i = 0; i < 100 && connections.open.get() > 0; i++) {
            Thread.sleep(20);
        }
        assertThat(connections.total).hasValue(1);
        assertThat(connections.open).hasValue(0);
    }
    
    private void assertContinues(PostService service) {
        assertThat(service.create(newUser)).isEqualTo("created by " + newUser);
        assertThatThrownBy(() -> service.create(usedUser))
                .isInstanceOf(RateLimitExceededException.class);
    }
}