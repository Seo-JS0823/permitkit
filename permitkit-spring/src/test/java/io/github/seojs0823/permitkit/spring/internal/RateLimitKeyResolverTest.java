package io.github.seojs0823.permitkit.spring.internal;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.lang.reflect.Method;
import java.util.List;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * {@link RateLimitKeyResolver}의 표현식 확인에 대한 테스트.
 */
class RateLimitKeyResolverTest {

    record PostRequest(String userId, List<String> tags) {
    }

    static class PostService {

        public void create(String userId, PostRequest request) {
        }
    }

    private final RateLimitKeyResolver resolver = new RateLimitKeyResolver();

    @ParameterizedTest
    @ValueSource(strings = {
            "#userId",
            "#request.userId",
            "#userId + ':' + #request.userId",
            "#p0",
            "#a1.userId",
            "#request.tags.?[#this == 'java']",
            "'everyone'"
    })
    @DisplayName("올바른 표현식은 통과한다")
    void acceptsValidKey(String key) {
        assertDoesNotThrow(() -> resolver.validate(key, method()));
    }

    @ParameterizedTest
    @ValueSource(strings = {"#usrId", "#userId + #usrId", "#userId.concat(#usrId)"})
    @DisplayName("없는 매개변수를 쓰면 그 이름을 알려 준다")
    void rejectsUnknownParameter(String key) {
        IllegalArgumentException e = assertThrows(IllegalArgumentException.class,
                () -> resolver.validate(key, method()));

        assertTrue(e.getMessage().contains("#usrId"));
    }

    @Test
    @DisplayName("문법이 틀린 표현식을 거부한다")
    void rejectsInvalidSyntax() {
        IllegalArgumentException e = assertThrows(IllegalArgumentException.class,
                () -> resolver.validate("#userId +", method()));

        assertTrue(e.getMessage().contains("invalid key expression"));
    }

    private static Method method() {
        return assertDoesNotThrow(
                () -> PostService.class.getDeclaredMethod("create", String.class, PostRequest.class));
    }
}