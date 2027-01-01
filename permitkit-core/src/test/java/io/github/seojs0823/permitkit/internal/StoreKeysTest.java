package io.github.seojs0823.permitkit.internal;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;

import java.time.Duration;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import io.github.seojs0823.permitkit.Limit;
import io.github.seojs0823.permitkit.RateLimitPolicy;

/**
 * {@link StoreKeys}에 대한 테스트.
 */
class StoreKeysTest {

    private static final Limit PER_MINUTE = Limit.fixedWindow(100, Duration.ofMinutes(1));
    private static final Limit PER_DAY = Limit.tokenBucket(1_000, Duration.ofDays(1));

    @Test
    @DisplayName("정해진 형식으로 만든다")
    void writesExactFormat() {
        assertEquals("permitkit:4:post:FIXED_WINDOW-PT1M:userA",
                keyOf("userA", "post", PER_MINUTE));
        assertEquals("permitkit:6:search:FIXED_WINDOW-PT1M,TOKEN_BUCKET-PT24H:userA",
                keyOf("userA", "search", PER_MINUTE, PER_DAY));
    }

    @Test
    @DisplayName("이름이나 키에 구분자가 있어도 겹치지 않는다")
    void neverCollidesWithSeparator() {
        String limit = "FIXED_WINDOW-100-PT1M";

        // 길이를 적지 않으면 둘 다 permitkit:a:(한도):b:(한도):c가 된다.
        assertNotEquals(
                keyOf("b:" + limit + ":c", "a", PER_MINUTE),
                keyOf("c", "a:" + limit + ":b", PER_MINUTE));
    }

    @Test
    @DisplayName("한도나 순서를 바꾸면 다른 키를 쓴다")
    void changesWithLimits() {
        String original = keyOf("userA", "post", PER_MINUTE, PER_DAY);

        assertNotEquals(original, keyOf("userA", "post", PER_MINUTE));
        assertNotEquals(original, keyOf("userA", "post", PER_DAY, PER_MINUTE));
    }
    
    @Test
    @DisplayName("허용량만 바꾸면 같은 키를 쓴다")
    void keepsKeyWhenOnlyPermitsChange() {
    	assertEquals(
    			keyOf("userA", "post", Limit.fixedWindow(100, Duration.ofMinutes(1))),
    			keyOf("userA", "post", Limit.fixedWindow(300, Duration.ofMinutes(1)))
    	);
    }

    @Test
    @DisplayName("접두사가 다르면 다른 키를 쓴다")
    void separatesKeyPrefixes() {
    	RateLimitPolicy post = RateLimitPolicy.of("post", PER_MINUTE);
    	
    	assertEquals("shop:4:post:FIXED_WINDOW-PT1M:kim", new StoreKeys("shop", post).of("kim"));
    	assertEquals("blog:4:post:FIXED_WINDOW-PT1M:kim", new StoreKeys("blog", post).of("kim"));
    }
    
    private static String keyOf(String key, String name, Limit... limits) {
        return new StoreKeys("permitkit", RateLimitPolicy.of(name, limits)).of(key);
    }
}