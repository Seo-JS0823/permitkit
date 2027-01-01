package io.github.seojs0823.permitkit.spring.internal;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.aop.framework.autoproxy.DefaultAdvisorAutoProxyCreator;
import org.springframework.beans.factory.config.ConfigurableListableBeanFactory;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import io.github.seojs0823.permitkit.RateLimiters;
import io.github.seojs0823.permitkit.spring.RateLimit;
import io.github.seojs0823.permitkit.spring.RateLimitConfigurationException;
import io.github.seojs0823.permitkit.spring.RateLimitExceededException;
import io.github.seojs0823.permitkit.spring.RateLimitKeyException;
import io.github.seojs0823.permitkit.spring.RateLimitKeyGenerator;

/**
 * {@link RateLimit#keyGenerator()}에 대한 테스트.
 */
class RateLimitKeyGeneratorTest {

    /** 지금 로그인한 사용자. 매개변수로 전달되지 않는 값을 흉내 낸다. */
    private static final ThreadLocal<String> LOGIN_USER = new ThreadLocal<>();

    static class PostService {

        @RateLimit(name = "post", keyGenerator = "loginUser", permits = 1, period = "1m")
        public String create() {
            return "created by " + LOGIN_USER.get();
        }
    }

    static class BothService {

        @RateLimit(name = "post", key = "#userId", keyGenerator = "loginUser", permits = 1, period = "1m")
        public String create(String userId) {
            return "created";
        }
    }

    static class MissingService {

        @RateLimit(name = "post", keyGenerator = "loginUsr", permits = 1, period = "1m")
        public String create() {
            return "created";
        }
    }

    static class WrongTypeService {

        @RateLimit(name = "post", keyGenerator = "notGenerator", permits = 1, period = "1m")
        public String create() {
            return "created";
        }
    }

    @Configuration
    static class Config {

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
            return new RateLimitAdvisor(registry, registry::keyGenerator);
        }

        @Bean
        RateLimitKeyGenerator loginUser() {
            return (method, arguments) -> {
                if ("broken".equals(LOGIN_USER.get())) {
                    throw new IllegalStateException("broken session");
                }
                return LOGIN_USER.get();
            };
        }

        @Bean
        String notGenerator() {
            return "text";
        }
    }

    @AfterEach
    void logout() {
        LOGIN_USER.remove();
    }

    @Test
    @DisplayName("매개변수에 없는 값으로 한도를 나눈다")
    void separatesGeneratedKeys() {
        try (var context = start(PostService.class)) {
            PostService service = context.getBean(PostService.class);

            LOGIN_USER.set("userA");
            service.create();
            assertThrows(RateLimitExceededException.class, service::create);

            LOGIN_USER.set("userB");
            assertEquals("created by userB", service.create());
        }
    }

    @Test
    @DisplayName("키가 null이거나 비어 있으면 메서드를 실행하지 않는다")
    void rejectsEmptyKey() {
        try (var context = start(PostService.class)) {
            PostService service = context.getBean(PostService.class);

            assertThrows(RateLimitKeyException.class, service::create);

            LOGIN_USER.set("");
            assertThrows(RateLimitKeyException.class, service::create);
        }
    }

    @Test
    @DisplayName("키를 구하다 실패하면 원인과 함께 알린다")
    void reportsGeneratorFailure() {
        try (var context = start(PostService.class)) {
            PostService service = context.getBean(PostService.class);
            LOGIN_USER.set("broken");

            RateLimitKeyException e = assertThrows(RateLimitKeyException.class, service::create);

            assertInstanceOf(IllegalStateException.class, e.getCause());
            assertTrue(e.getMessage().contains("keyGenerator: loginUser"));
        }
    }

    @Test
    @DisplayName("key와 keyGenerator를 함께 적으면 시작하지 않는다")
    void rejectsKeyWithKeyGenerator() {
        assertStartFails(BothService.class, "not both");
    }

    @Test
    @DisplayName("그 이름의 빈이 없으면 시작하지 않는다")
    void rejectsMissingBean() {
        assertStartFails(MissingService.class, "no RateLimitKeyGenerator bean named loginUsr");
    }

    @Test
    @DisplayName("그 이름의 빈이 키 생성기가 아니면 시작하지 않는다")
    void rejectsWrongType() {
        assertStartFails(WrongTypeService.class, "is not a RateLimitKeyGenerator");
    }

    private static void assertStartFails(Class<?> bean, String message) {
        RateLimitConfigurationException e =
                assertThrows(RateLimitConfigurationException.class, () -> start(bean));

        assertTrue(e.getMessage().contains(message), e.getMessage());
    }

    private static AnnotationConfigApplicationContext start(Class<?> bean) {
        AnnotationConfigApplicationContext context = new AnnotationConfigApplicationContext();
        context.register(Config.class, bean);
        context.refresh();
        return context;
    }
}