package io.github.seojs0823.permitkit.spring.boot;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Duration;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.boot.autoconfigure.EnableAutoConfiguration;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import io.github.seojs0823.permitkit.RateLimitStore;
import io.github.seojs0823.permitkit.spring.RateLimit;
import io.github.seojs0823.permitkit.spring.RateLimitStoreException;

/**
 * 저장소가 느리거나 고장 났을 때의 설정에 대한 테스트.
 */
class PermitKitStoreFailureTest {

		/** 한도는 설정 파일에 맡기는 서비스. */
		static class AccountService {
				
				@RateLimit(name = "search")
				public String search() {
						return "found";
				}
				
				@RateLimit(name = "login")
				public String login() {
						return "welcome";
				}
		}
		
    static class PostService {

        @RateLimit(name = "post", permits = 5, period = "1m")
        public String create() {
            return "created";
        }
    }

    /** 읽을 때마다 0.5초가 걸리는 저장소. */
    static class SlowStore implements RateLimitStore {

        @Override
        public Snapshot read(String key) {
            try {
                Thread.sleep(500);
            } catch (InterruptedException e) {
                throw new IllegalStateException(e);
            }
            return new Snapshot(null, null);
        }

        @Override
        public boolean compareAndSet(String key, byte[] expected, byte[] next, Duration timeToLive) {
            return true;
        }
    }

    /** 항상 실패하는 저장소. */
    static class BrokenStore implements RateLimitStore {

        @Override
        public Snapshot read(String key) {
            throw new IllegalStateException("store is down");
        }

        @Override
        public boolean compareAndSet(String key, byte[] expected, byte[] next, Duration timeToLive) {
            throw new IllegalStateException("store is down");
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
    static class SlowStoreConfig {

        @Bean
        SlowStore slowStore() {
            return new SlowStore();
        }
    }

    @Configuration
    static class BrokenStoreConfig {

        @Bean
        BrokenStore brokenStore() {
            return new BrokenStore();
        }
    }
    
    @Configuration
    static class AccountConfig {
    		
    		@Bean
    		AccountService accountService() {
    				return new AccountService();
    		}
    }

    private final ApplicationContextRunner app =
            new ApplicationContextRunner().withUserConfiguration(UserApp.class);
    
    /** 저장소가 고장 났고, 조회와 로그인이 함께 있는 앱 */
    private final ApplicationContextRunner accountApp = 
    				app.withUserConfiguration(BrokenStoreConfig.class, AccountConfig.class)
    						.withPropertyValues(
    								"permitkit.policies.search.permits=100",
    								"permitkit.policies.search.period=1m",
    								"permitkit.policies.login.permits=5",
    								"permitkit.policies.login.period=1m");
    
    @Test
    @DisplayName("max-in-flight가 0이면 시작을 멈춘다")
    void rejectsZeroMaxInFlight() {
        app.withPropertyValues("permitkit.store=memory", "permitkit.max-in-flight=0")
                .run(context -> assertThat(context).getFailure()
                        .rootCause()
                        .hasMessageContaining("maxInFlight must be positive"));
    }
    
    @Test
    @DisplayName("정책에 allow를 적으면 그 정책만 통과시킨다")
    void allowsOnlyChosenPolicy() {
        accountApp.withPropertyValues("permitkit.policies.search.on-store-failure=allow").run(context -> {
            AccountService accounts = context.getBean(AccountService.class);

            assertThat(accounts.search()).isEqualTo("found");
            assertThatThrownBy(accounts::login).isInstanceOf(RateLimitStoreException.class);
        });
    }

    @Test
    @DisplayName("전체를 allow로 열어 두어도 정책에 적은 deny가 이긴다")
    void prefersPolicySetting() {
        accountApp.withPropertyValues(
                "permitkit.on-store-failure=allow",
                "permitkit.policies.login.on-store-failure=deny").run(context -> {
            AccountService accounts = context.getBean(AccountService.class);

            assertThat(accounts.search()).isEqualTo("found");
            assertThatThrownBy(accounts::login).isInstanceOf(RateLimitStoreException.class);
        });
    }

    @Test
    @DisplayName("설정하지 않으면 느린 저장소를 오래 기다리지 않고 거부한다")
    void rejectsSlowStoreByDefault() {
        app.withUserConfiguration(SlowStoreConfig.class).run(context ->
                assertThatThrownBy(() -> context.getBean(PostService.class).create())
                        .isInstanceOf(RateLimitStoreException.class));
    }

    @Test
    @DisplayName("store-timeout을 늘리면 느린 저장소를 기다린다")
    void waitsForStoreTimeout() {
        app.withUserConfiguration(SlowStoreConfig.class)
                .withPropertyValues("permitkit.store-timeout=10s")
                .run(context -> assertThat(context.getBean(PostService.class).create())
                        .isEqualTo("created"));
    }

    @Test
    @DisplayName("on-store-failure가 allow이면 저장소가 고장 나도 통과시킨다")
    void allowsOnStoreFailure() {
        app.withUserConfiguration(BrokenStoreConfig.class)
                .withPropertyValues("permitkit.on-store-failure=allow")
                .run(context -> assertThat(context.getBean(PostService.class).create())
                        .isEqualTo("created"));
    }

    @Test
    @DisplayName("store-timeout이 0이면 시작을 멈춘다")
    void rejectsZeroTimeout() {
        app.withPropertyValues("permitkit.store=memory", "permitkit.store-timeout=0ms")
                .run(context -> assertThat(context).getFailure()
                        .rootCause()
                        .hasMessageContaining("must be positive"));
    }
}