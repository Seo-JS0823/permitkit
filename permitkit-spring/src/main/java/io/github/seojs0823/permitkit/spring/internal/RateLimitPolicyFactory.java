package io.github.seojs0823.permitkit.spring.internal;

import java.lang.reflect.Method;
import java.time.Duration;

import io.github.seojs0823.permitkit.Limit;
import io.github.seojs0823.permitkit.RateLimitPolicy;
import io.github.seojs0823.permitkit.RateLimitType;
import io.github.seojs0823.permitkit.spring.RateLimit;
import io.github.seojs0823.permitkit.spring.RateLimitConfigurationException;

/**
 * {@link RateLimit}에 적힌 값으로 {@link RateLimitPolicy}를 만든다.
 */
final class RateLimitPolicyFactory {

	/**
	 * @param method 어노테이션이 붙은 메서드. 오류 메시지에 위치를 적는 데 사용한다.
	 * @param rateLimit 정책으로 바꿀 어노테이션
	 * @throws RateLimitConfigurationException 어노테이션의 값이 잘못된 경우
	 */
	RateLimitPolicy create(Method method, RateLimit rateLimit) {
		try {
			Duration period = PeriodParser.parse(rateLimit.period());
			Limit limit = createLimit(rateLimit.type(), rateLimit.permits(), period);
			return RateLimitPolicy.of(rateLimit.name(), limit);
		} catch (IllegalArgumentException e) {
			String location = method.getDeclaringClass().getSimpleName() + "." + method.getName();
			throw new RateLimitConfigurationException(
					"invalid @RateLimit on " + location + ":" + e.getMessage(), e);
		}
	}
	
	private static Limit createLimit(RateLimitType type, long permits, Duration period) {
		return switch (type) {
				case FIXED_WINDOW -> Limit.fixedWindow(permits, period);
				case LEAKY_BUCKET -> Limit.leakyBucket(permits, period);
				case SLIDING_WINDOW_LOG -> Limit.slidingWindowLog(permits, period);
				case TOKEN_BUCKET -> Limit.tokenBucket(permits, period);
		};
	}
}
