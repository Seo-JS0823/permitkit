package io.github.seojs0823.permitkit.spring.internal;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.lang.reflect.Proxy;

import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.aop.framework.autoproxy.DefaultAdvisorAutoProxyCreator;
import org.springframework.beans.factory.FactoryBean;
import org.springframework.beans.factory.config.ConfigurableListableBeanFactory;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Lazy;

import io.github.seojs0823.permitkit.RateLimiters;
import io.github.seojs0823.permitkit.spring.RateLimit;
import io.github.seojs0823.permitkit.spring.RateLimitConfigurationException;
import io.github.seojs0823.permitkit.spring.RateLimitExceededException;

/**
 * {@link RateLimit}을 붙인 위치에 따라 적용하거나 시작을 멈추는지 검증한다.
 */
class RateLimitDeclarationTest {

    interface PostService {

        @RateLimit(name = "post", permits = 1, period = "1m")
        String create();
    }

    /** 인터페이스에만 어노테이션이 있다. */
    static class PlainPostService implements PostService {

        @Override
        public String create() {
            return "created";
        }
    }

    /** 인터페이스와 구현 클래스에 모두 어노테이션이 있다. */
    static class LimitedPostService implements PostService {

        @Override
        @RateLimit(name = "post", permits = 1, period = "1m")
        public String create() {
            return "created";
        }
    }

    /** 부모의 메서드를 그대로 물려받는다. */
    static class InheritingPostService extends LimitedPostService {}

    /** 부모의 메서드를 재정의하면서 어노테이션을 빠뜨렸다. */
    static class OverridingPostService extends LimitedPostService {

        @Override
        public String create() {
            return "overridden";
        }
    }

    interface Saver<T> {

        @RateLimit(name = "save", permits = 1, period = "1m")
        void save(T value);
    }

    /** 제네릭 인터페이스라서 인터페이스와 매개변수의 타입이 다르다. */
    static class TextSaver implements Saver<String> {

        @Override
        public void save(String value) {}
    }

    /** 구현 클래스 없이 인터페이스만으로 빈을 만든다. */
    @Configuration
    static class GeneratedConfig {

        @Bean
        PostService postService() {
            return (PostService) Proxy.newProxyInstance(
                    getClass().getClassLoader(), new Class<?>[] {PostService.class},
                    (proxy, method, arguments) -> "generated");
        }
    }

    /** 시작할 때는 만들지 않아서 구현 클래스를 아직 알 수 없다. */
    @Configuration
    static class LazyConfig {
    		
    		@Bean
    		@Lazy
    		PostService postService() {
    				return new LimitedPostService();
    		}
    }
    
    /** 타입은 인터페이스라고 알려 주지만, 어노테이션이 있는 구현 클래스를 만든다. */
    static class PostServiceFactory implements FactoryBean<PostService> {
	
				@Override
				public @Nullable PostService getObject() throws Exception {
						return new LimitedPostService();
				}
	
				@Override
				public Class<?> getObjectType() {
						return PostService.class;
				}
    }
    
    @Configuration
    static class RateLimitConfig {

        @Bean
        static DefaultAdvisorAutoProxyCreator autoProxyCreator() {
            return new DefaultAdvisorAutoProxyCreator();
        }

        @Bean
        RateLimitRegistry rateLimitRegistry(ConfigurableListableBeanFactory beanFactory) {
            return new RateLimitRegistry(beanFactory, RateLimiters.builder());
        }

        @Bean
        RateLimitAdvisor rateLimitAdvisor(RateLimitRegistry registry) {
            return new RateLimitAdvisor(registry);
        }
    }

    @Test
    @DisplayName("인터페이스에만 붙이면 옮길 곳을 알려 주고 시작하지 않는다")
    void rejectsInterfaceOnly() {
        RateLimitConfigurationException e = assertThrows(RateLimitConfigurationException.class,
                () -> start(PlainPostService.class));

        assertTrue(e.getMessage().contains("PostService.create"));
        assertTrue(e.getMessage().contains("PlainPostService.create"));
    }

    @Test
    @DisplayName("제네릭 인터페이스에만 붙여도 시작하지 않는다")
    void rejectsGenericInterfaceOnly() {
        assertThrows(RateLimitConfigurationException.class, () -> start(TextSaver.class));
    }

    @Test
    @DisplayName("재정의하면서 어노테이션을 빠뜨리면 시작하지 않는다")
    void rejectsOverrideWithoutAnnotation() {
        assertThrows(RateLimitConfigurationException.class,
                () -> start(OverridingPostService.class));
    }

    @Test
    @DisplayName("구현 클래스가 없는 빈의 인터페이스에 붙이면 시작하지 않는다")
    void rejectsGeneratedBean() {
        assertThrows(RateLimitConfigurationException.class, () -> start(GeneratedConfig.class));
    }

    @Test
    @DisplayName("구현 클래스에 붙이면 인터페이스에도 있든, 물려받았든 적용한다")
    void appliesToImplementation() {
        for (Class<?> bean : new Class<?>[] {LimitedPostService.class, InheritingPostService.class}) {
            try (var context = start(bean)) {
                PostService service = context.getBean(PostService.class);

                assertEquals("created", service.create());
                assertThrows(RateLimitExceededException.class, service::create);
            }
        }
    }

    @Test
    @DisplayName("빈의 타입이 인터페이스여도 구현 클래스에 붙어 있으면 시작을 막지 않는다")
    void startsWhenBeanTypeIsInterface() {
        for (Class<?> bean : new Class<?>[] {LazyConfig.class, PostServiceFactory.class}) {
            try (var context = start(bean)) {
                PostService service = context.getBean(PostService.class);

                assertEquals("created", service.create());
                assertThrows(RateLimitExceededException.class, service::create);
            }
        }
    }
    
    private static AnnotationConfigApplicationContext start(Class<?> bean) {
        AnnotationConfigApplicationContext context = new AnnotationConfigApplicationContext();
        context.register(RateLimitConfig.class, bean);
        context.refresh();
        return context;
    }
}