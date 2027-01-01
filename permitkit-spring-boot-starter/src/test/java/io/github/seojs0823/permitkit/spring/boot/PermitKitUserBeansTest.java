package io.github.seojs0823.permitkit.spring.boot;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Duration;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.aop.support.AopUtils;
import org.springframework.beans.factory.NoUniqueBeanDefinitionException;
import org.springframework.boot.autoconfigure.EnableAutoConfiguration;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.annotation.Order;

import io.github.seojs0823.permitkit.RateLimitListener;
import io.github.seojs0823.permitkit.RateLimitStore;
import io.github.seojs0823.permitkit.RateLimitType;
import io.github.seojs0823.permitkit.spring.RateLimit;
import io.github.seojs0823.permitkit.spring.RateLimitKeyGenerator;

/**
 * 사용자가 등록한 빈을 {@link PermitKitAutoConfiguration}이 사용하는지에 대한 테스트.
 */
class PermitKitUserBeansTest {

    static class PostService {

        @RateLimit(name = "post", permits = 5, period = "1m", type = RateLimitType.FIXED_WINDOW)
        public String create() {
            return "created";
        }
    }

    /** 저장소가 사용하는 사용자의 빈. 여기에도 한도가 걸려 있다. */
    static class StoreClient {

        @RateLimit(name = "store-admin", permits = 5, period = "1m")
        public void clear() {
        }
    }

    /** 저장한 키만 기억하는 저장소. */
    static class RecordingStore implements RateLimitStore {

        final List<String> savedKeys = new CopyOnWriteArrayList<>();

        @Override
        public Snapshot read(String key) {
            return new Snapshot(null, null);
        }

        @Override
        public boolean compareAndSet(String key, byte[] expected, byte[] next, Duration timeToLive) {
            savedKeys.add(key);
            return true;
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
    static class StoreConfig {

        @Bean
        StoreClient storeClient() {
            return new StoreClient();
        }

        @Bean
        RecordingStore recordingStore(StoreClient client) {
            return new RecordingStore();
        }
    }

    @Configuration
    static class AnotherStoreConfig {

        @Bean
        RecordingStore anotherStore() {
            return new RecordingStore();
        }
    }

    @Configuration
    static class ListenerConfig {

        @Bean
        List<String> events() {
            return new CopyOnWriteArrayList<>();
        }

        @Bean
        @Order(2)
        RateLimitListener second(List<String> events) {
            return (policyName, result, waited) -> events.add("second: " + result.outcome());
        }

        @Bean
        @Order(1)
        RateLimitListener first(List<String> events) {
            return (policyName, result, waited) -> events.add("first: " + result.outcome());
        }
    }
    
    @Configuration
    static class KeyGeneratorConfig {
    		
    		@Bean
    		CommentService commentService() {
    				return new CommentService();
    		}
    		
    		@Bean
    		RateLimitKeyGenerator fixedUser() {
    				return (method, arguments) -> "userA";
    		}
    }

    static class CommentService {
    		
    		@RateLimit(name = "comment", keyGenerator = "fixedUser", permits = 5, period = "1m")
    		public String create() {
    				return "created";
    		}
    }
    
    private final ApplicationContextRunner app =
            new ApplicationContextRunner().withUserConfiguration(UserApp.class)
            		.withPropertyValues("permitkit.store=memory");

    @Test
    @DisplayName("사용자가 등록한 키 생성기로 키를 만든다")
    void usesKeyGenerator() {
    		app.withUserConfiguration(StoreConfig.class, KeyGeneratorConfig.class).run(context -> {
    				context.getBean(CommentService.class).create();
    				
    				assertThat(context.getBean(RecordingStore.class).savedKeys)
    						.singleElement().asString().endsWith(":userA");
    		});
    }
    
    @Test
    @DisplayName("사용자가 등록한 저장소를 사용한다")
    void usesUserStore() {
        app.withUserConfiguration(StoreConfig.class).run(context -> {
            context.getBean(PostService.class).create();

            assertThat(context.getBean(RecordingStore.class).savedKeys).hasSize(1);
        });
    }

    @Test
    @DisplayName("저장소가 둘이면 시작하지 않는다")
    void rejectsTwoStores() {
        app.withUserConfiguration(StoreConfig.class, AnotherStoreConfig.class)
                .run(context -> assertThat(context).getFailure()
                        .hasRootCauseInstanceOf(NoUniqueBeanDefinitionException.class));
    }

    @Test
    @DisplayName("사용자가 등록한 리스너를 모두 순서대로 부른다")
    @SuppressWarnings("unchecked")
    void notifiesEveryListener() {
        app.withUserConfiguration(ListenerConfig.class).run(context -> {
            context.getBean(PostService.class).create();

            assertThat((List<String>) context.getBean("events"))
                    .containsExactly("first: ALLOWED", "second: ALLOWED");
        });
    }

    @Test
    @DisplayName("저장소가 사용하는 빈에도 한도를 적용한다")
    void limitsBeanUsedByStore() {
        app.withUserConfiguration(StoreConfig.class).run(context ->
                assertThat(AopUtils.isAopProxy(context.getBean(StoreClient.class))).isTrue());
    }
}