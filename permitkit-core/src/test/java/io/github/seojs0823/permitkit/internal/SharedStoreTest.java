package io.github.seojs0823.permitkit.internal;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Duration;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import io.github.seojs0823.permitkit.Limit;
import io.github.seojs0823.permitkit.RateLimitPolicy;
import io.github.seojs0823.permitkit.RateLimitStore;
import io.github.seojs0823.permitkit.RateLimiters;

/**
 * 저장소를 지정한 {@link RateLimiters}에 대한 테스트. {@code RateLimiters} 하나를 서버 한
 * 대로 본다.
 */
class SharedStoreTest {

    private static final Limit ONE_PER_MINUTE = Limit.fixedWindow(1, Duration.ofMinutes(1));
    private static final Limit TEN_PER_MINUTE = Limit.tokenBucket(10, Duration.ofMinutes(1));

    private final FakeTime time = new FakeTime();
    private final RateLimitStore store = new MapRateLimitStore(time);

    @Test
    @DisplayName("같은 저장소를 쓰는 서버끼리 한도를 함께 쓴다")
    void sharesLimitBetweenServers() {
        RateLimiters serverA = server(RateLimitPolicy.of("post", ONE_PER_MINUTE));
        RateLimiters serverB = server(RateLimitPolicy.of("post", ONE_PER_MINUTE));

        assertTrue(serverA.get("post").tryAcquire("userA").isAllowed());
        assertFalse(serverB.get("post").tryAcquire("userA").isAllowed());
        assertTrue(serverB.get("post").tryAcquire("userB").isAllowed());
    }

    @Test
    @DisplayName("같은 저장소에 같은 키를 써도 정책끼리 섞이지 않는다")
    void separatesPolicies() {
        RateLimiters server = server(
                RateLimitPolicy.of("post", ONE_PER_MINUTE),
                RateLimitPolicy.of("search", ONE_PER_MINUTE));

        assertTrue(server.get("post").tryAcquire("userA").isAllowed());
        assertTrue(server.get("search").tryAcquire("userA").isAllowed());
        assertFalse(server.get("post").tryAcquire("userA").isAllowed());
    }

    @Test
    @DisplayName("한도의 순서를 바꿔 배포하면 이전 상태를 읽지 않고 새로 센다")
    void startsOverWhenLimitsChange() {
        RateLimiters yesterday = server(
                RateLimitPolicy.of("post", ONE_PER_MINUTE, TEN_PER_MINUTE));
        RateLimiters today = server(
                RateLimitPolicy.of("post", TEN_PER_MINUTE, ONE_PER_MINUTE));
        yesterday.get("post").tryAcquire("userA");

        assertTrue(today.get("post").tryAcquire("userA").isAllowed());
        // 새 키를 쓰므로 어제 버전의 서버가 저장한 상태는 그대로 남아 있다.
        assertFalse(yesterday.get("post").tryAcquire("userA").isAllowed());
    }

    @Test
    @DisplayName("저장소로 null을 지정할 수 없다")
    void rejectsNullStore() {
        assertThrows(NullPointerException.class, () -> RateLimiters.builder().store(null));
    }
    
    @Test
    @DisplayName("허용량을 줄여 배포하면 쓴 횟수를 이어서 새고, 모아 둔 토큰은 새 허용량까지만 남는다")
    void keepsCountWhenOnlyPermitsChange() {
    	Duration minute = Duration.ofMinutes(1);
    	RateLimiters yesterday = server(
    			RateLimitPolicy.of("post", Limit.fixedWindow(3, minute)),
    			RateLimitPolicy.of("search", Limit.fixedWindow(10, minute)));
    	RateLimiters today = server(
    			RateLimitPolicy.of("post", Limit.fixedWindow(2, minute)),
    			RateLimitPolicy.of("search", Limit.tokenBucket(2, minute)));
    	yesterday.get("post").tryAcquire("userA");
    	yesterday.get("search").tryAcquire("userA");
    	
    	assertTrue(today.get("post").tryAcquire("userA").isAllowed());
    	assertFalse(today.get("post").tryAcquire("userA").isAllowed());
    	assertTrue(today.get("search").tryAcquire("userA").isAllowed());
      assertTrue(today.get("search").tryAcquire("userA").isAllowed());
      assertFalse(today.get("search").tryAcquire("userA").isAllowed());
    }

    private RateLimiters server(RateLimitPolicy... policies) {
        RateLimiters.Builder builder = RateLimiters.builder()
        		.store(store)
        		.storeTimeout(Duration.ofSeconds(5))
        		.clock(time);
        for (RateLimitPolicy policy : policies) {
            builder.policy(policy);
        }
        return builder.build();
    }
}