package io.github.seojs0823.permitkit.spring;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.time.Duration;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.aop.framework.ProxyFactory;

import io.github.seojs0823.permitkit.Limit;
import io.github.seojs0823.permitkit.RateLimitPolicy;
import io.github.seojs0823.permitkit.RateLimiters;
import io.github.seojs0823.permitkit.spring.internal.RateLimitInterceptor;

/**
 * {@link RateLimit#key()}에 대한 테스트.
 */
class RateLimitKeyTest {

    record PostRequest(String userId, String title) {
    }

    static class PostService {

        @RateLimit(name = "post", key = "#userId")
        public String create(String userId) {
            return "created by " + userId;
        }

        @RateLimit(name = "post", key = "#request.userId")
        public String createFrom(PostRequest request) {
            return "created by " + request.userId();
        }

        @RateLimit(name = "post")
        public String createShared(String userId) {
            return "created by " + userId;
        }
    }

    private final PostService service = proxy(RateLimiters.builder()
            .policy(RateLimitPolicy.of("post", Limit.fixedWindow(1, Duration.ofMinutes(1))))
            .build());

    @Test
    @DisplayName("사용자마다 한도를 따로 센다")
    void separatesUsers() {
        service.create("userA");

        assertThrows(RateLimitExceededException.class, () -> service.create("userA"));
        assertEquals("created by userB", service.create("userB"));
    }

    @Test
    @DisplayName("객체 안의 값도 키로 쓸 수 있다")
    void readsNestedValue() {
        service.createFrom(new PostRequest("userA", "first"));

        assertThrows(RateLimitExceededException.class,
                () -> service.createFrom(new PostRequest("userA", "second")));
        assertEquals("created by userB", service.createFrom(new PostRequest("userB", "first")));
    }

    @Test
    @DisplayName("key가 없으면 모두가 한도 하나를 함께 쓴다")
    void sharesLimitWithoutKey() {
        service.createShared("userA");

        assertThrows(RateLimitExceededException.class, () -> service.createShared("userB"));
    }

    @Test
    @DisplayName("키가 null이거나 빈 문자열이면 메서드를 실행하지 않는다")
    void rejectsEmptyKey() {
        assertThrows(RateLimitKeyException.class, () -> service.create(null));
        assertThrows(RateLimitKeyException.class, () -> service.create(""));
    }

    @Test
    @DisplayName("키를 계산하다 실패하면 원인과 함께 알린다")
    void reportsEvaluationFailure() {
        RateLimitKeyException e =
                assertThrows(RateLimitKeyException.class, () -> service.createFrom(null));

        assertEquals("post", e.policyName());
        assertNotNull(e.getCause());
    }

    private static PostService proxy(RateLimiters limiters) {
        ProxyFactory factory = new ProxyFactory(new PostService());
        factory.addAdvice(new RateLimitInterceptor(() -> limiters));
        return (PostService) factory.getProxy();
    }
}