package io.github.seojs0823.permitkit.spring.internal;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;

import org.aopalliance.intercept.MethodInterceptor;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.aop.Advisor;
import org.springframework.aop.framework.autoproxy.DefaultAdvisorAutoProxyCreator;
import org.springframework.aop.support.AopUtils;
import org.springframework.aop.support.DefaultPointcutAdvisor;
import org.springframework.aop.support.annotation.AnnotationMatchingPointcut;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import io.github.seojs0823.permitkit.Limit;
import io.github.seojs0823.permitkit.RateLimitPolicy;
import io.github.seojs0823.permitkit.RateLimiters;
import io.github.seojs0823.permitkit.spring.RateLimit;
import io.github.seojs0823.permitkit.spring.RateLimitExceededException;

/**
 * {@link RateLimitAdvisor}에 대한 테스트.
 */
class RateLimitAdvisorTest {

    static class PostService {

        @RateLimit(name = "post", key = "#userId")
        public String create(String userId) {
            return "created by " + userId;
        }

        public void createTwice(String userId) {
            create(userId);
            create(userId);
        }
    }

    static class PlainService {

        public String find() {
            return "found";
        }
    }

    @Configuration
    static class TestConfig {

        /** 등록된 Advisor를 모아 빈을 대리인으로 바꾼다. */
        @Bean
        static DefaultAdvisorAutoProxyCreator autoProxyCreator() {
            return new DefaultAdvisorAutoProxyCreator();
        }

        @Bean
        List<String> transactionLog() {
            return new ArrayList<>();
        }

        /** 트랜잭션을 흉내 낸다. 순서를 지정하지 않아 가장 나중에 실행된다. */
        @Bean
        Advisor transactionAdvisor(List<String> transactionLog) {
            MethodInterceptor begin = invocation -> {
                transactionLog.add("begin");
                return invocation.proceed();
            };
            return new DefaultPointcutAdvisor(
                    AnnotationMatchingPointcut.forMethodAnnotation(RateLimit.class), begin);
        }

        @Bean
        RateLimiters rateLimiters() {
            return RateLimiters.builder()
                    .policy(RateLimitPolicy.of("post", Limit.fixedWindow(1, Duration.ofMinutes(1))))
                    .build();
        }

        @Bean
        RateLimitAdvisor rateLimitAdvisor(RateLimiters rateLimiters) {
            return new RateLimitAdvisor(() -> rateLimiters);
        }

        @Bean
        PostService postService() {
            return new PostService();
        }

        @Bean
        PlainService plainService() {
            return new PlainService();
        }
    }

    private final AnnotationConfigApplicationContext context =
            new AnnotationConfigApplicationContext(TestConfig.class);

    @AfterEach
    void closeContext() {
        context.close();
    }

    @Test
    @DisplayName("빈으로 등록만 해도 한도를 적용한다")
    void limitsBean() {
        PostService service = context.getBean(PostService.class);

        assertEquals("created by userA", service.create("userA"));
        assertThrows(RateLimitExceededException.class, () -> service.create("userA"));
        assertEquals("created by userB", service.create("userB"));
    }

    @Test
    @DisplayName("어노테이션이 있는 빈만 대리인으로 바꾼다")
    void proxiesOnlyAnnotatedBean() {
        assertTrue(AopUtils.isAopProxy(context.getBean(PostService.class)));
        assertFalse(AopUtils.isAopProxy(context.getBean(PlainService.class)));
    }

    @Test
    @DisplayName("한도를 넘으면 트랜잭션을 시작하지 않는다")
    @SuppressWarnings("unchecked")
    void runsBeforeTransaction() {
        PostService service = context.getBean(PostService.class);
        List<String> log = (List<String>) context.getBean("transactionLog");

        service.create("userA");
        assertThrows(RateLimitExceededException.class, () -> service.create("userA"));

        assertEquals(List.of("begin"), log);
    }

    @Test
    @DisplayName("같은 객체 안에서 부르면 대리인을 거치지 않아 제한되지 않는다")
    void doesNotLimitSelfInvocation() {
        PostService service = context.getBean(PostService.class);

        service.createTwice("userA");

        assertEquals("created by userA", service.create("userA"));
    }
}