package io.github.seojs0823.permitkit.spring;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Duration;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.aop.framework.ProxyFactory;

import io.github.seojs0823.permitkit.Limit;
import io.github.seojs0823.permitkit.RateLimitPolicy;
import io.github.seojs0823.permitkit.RateLimitStore;
import io.github.seojs0823.permitkit.RateLimiters;
import io.github.seojs0823.permitkit.spring.internal.RateLimitInterceptor;

/**
 * {@link RateLimitInterceptor}에 대한 테스트.
 */
class RateLimitInterceptorTest {

    /** 제한할 메서드가 있는 평범한 클래스. 한도에 대한 코드가 없다. */
    static class PostService {

        int created = 0;

        @RateLimit(name = "post")
        public String create(String title) {
            created++;
            return "created: " + title;
        }
        
        @RateLimit(name = "post", maxWait = "5m")
        public String createPatiently(String title) {
        		created++;
        		return "created: " + title;
        }

        public String find() {
            return "found";
        }
    }

    private static final RateLimitPolicy TWO_PER_MINUTE =
            RateLimitPolicy.of("post", Limit.fixedWindow(2, Duration.ofMinutes(1)));

    private final PostService target = new PostService();

    @Test
    @DisplayName("한도 안에서는 원래 메서드의 결과를 그대로 돌려준다")
    void returnsOriginalResult() {
        PostService service = proxy(RateLimiters.builder().policy(TWO_PER_MINUTE).build());

        assertEquals("created: hello", service.create("hello"));
        assertEquals(1, target.created);
    }

    @Test
    @DisplayName("한도를 넘으면 메서드를 실행하지 않고 예외를 던진다")
    void blocksExceededCall() {
        PostService service = proxy(RateLimiters.builder().policy(TWO_PER_MINUTE).build());
        service.create("1");
        service.create("2");

        RateLimitExceededException e =
                assertThrows(RateLimitExceededException.class, () -> service.create("3"));

        assertEquals("post", e.policyName());
        assertTrue(e.retryAfter().isPositive());
        assertEquals(2, target.created);
    }

    @Test
    @DisplayName("어노테이션이 없는 메서드는 제한하지 않는다")
    void ignoresMethodWithoutAnnotation() {
        PostService service = proxy(RateLimiters.builder().policy(TWO_PER_MINUTE).build());

        for (int i = 0; i < 10; i++) {
            assertEquals("found", service.find());
        }
    }

    @Test
    @DisplayName("저장소 장애로 막은 요청은 한도 초과와 다른 예외로 알린다")
    void reportsStoreFailure() {
        PostService service = proxy(RateLimiters.builder()
                .policy(TWO_PER_MINUTE)
                .store(new BrokenStore())
                .build());

        assertThrows(RateLimitStoreException.class, () -> service.create("1"));
        assertEquals(0, target.created);
    }
    
    @Test
    @DisplayName("maxWait를 적으면 한도가 풀릴 때까지 기다렸다가 실행한다")
    void waitsWithinMaxWait() {
    		PostService service = proxy(RateLimiters.builder()
    				.policy(RateLimitPolicy.of("post", Limit.tokenBucket(1, Duration.ofMillis(200))))
    				.build());
    		
    		service.createPatiently("1");
    		
    		assertEquals("created: 2", service.createPatiently("2"));
    }
    
    @Test
    @DisplayName("기다리는 중에 인터럽트되면 메서드를 실행하지 않고 알린다")
    void reportsInterruption() {
    		PostService service = proxy(RateLimiters.builder()
    				.policy(RateLimitPolicy.of("post", Limit.tokenBucket(1, Duration.ofMinutes(1))))
    				.build());
    		
    		service.createPatiently("1");
    		
    		// 미리 인터럽트해 두면 기다리지 않고 바로 멈춘다.
    		Thread.currentThread().interrupt();
    		
    		assertThrows(RateLimitInterruptedException.class, () -> service.createPatiently("2"));
    		// 인터럽트 상태가 남아 있는지 확인하면서, 다음 테스트를 위해 지운다.
    		assertTrue(Thread.interrupted());
    		assertEquals(1, target.created);
    }

    /** 진짜 객체 앞에 대리인을 세운다. */
    private PostService proxy(RateLimiters limiters) {
        ProxyFactory factory = new ProxyFactory(target);
        factory.addAdvice(new RateLimitInterceptor(() -> limiters));
        return (PostService) factory.getProxy();
    }

    /** 항상 실패하는 저장소. */
    private static final class BrokenStore implements RateLimitStore {

        @Override
        public Snapshot read(String key) {
            throw new IllegalStateException("broken store");
        }

        @Override
        public boolean compareAndSet(String key, byte[] expected, byte[] next, Duration timeToLive) {
            throw new IllegalStateException("broken store");
        }
    }
}