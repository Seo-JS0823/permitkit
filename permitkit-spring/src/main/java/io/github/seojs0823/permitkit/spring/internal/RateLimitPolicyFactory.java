package io.github.seojs0823.permitkit.spring.internal;

import java.lang.reflect.Method;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;

import io.github.seojs0823.permitkit.Limit;
import io.github.seojs0823.permitkit.RateLimitPolicy;
import io.github.seojs0823.permitkit.RateLimitType;
import io.github.seojs0823.permitkit.spring.RateLimit;
import io.github.seojs0823.permitkit.spring.RateLimitConfigurationException;

/**
 * {@link RateLimit}에 적힌 값으로 {@link RateLimitPolicy}를 만든다.
 */
public final class RateLimitPolicyFactory {

	/**
	 * @param method 어노테이션이 붙은 메서드. 오류 메시지에 위치를 적는 데 사용한다.
	 * @param rateLimit 정책으로 바꿀 어노테이션
	 * @throws RateLimitConfigurationException 어노테이션의 값이 잘못된 경우
	 */
	RateLimitPolicy create(Method method, RateLimit rateLimit) {
		try {
			if (rateLimit.limits().length == 0) {
				Duration period = PeriodParser.parse(rateLimit.period());
				return RateLimitPolicy.of(rateLimit.name(),
						createLimit(rateLimit.type(), rateLimit.permits(), period, rateLimit.burst()));
			}
			
			if (   rateLimit.permits() != 0
					|| !rateLimit.period().isEmpty()
					|| rateLimit.burst() != 0) {
				throw new IllegalArgumentException(
						"use either limits or permits and period (with burst), not both");
			}
			
			List<Limit> limits = new ArrayList<>();
			for (var limit : rateLimit.limits()) {
				Duration period = PeriodParser.parse(limit.period());
				limits.add(createLimit(limit.type(), limit.permits(), period, limit.burst()));
			}
			
			return new RateLimitPolicy(rateLimit.name(), limits);
		} catch (IllegalArgumentException e) {
			String location = method.getDeclaringClass().getSimpleName() + "." + method.getName();
			throw new RateLimitConfigurationException(
					"invalid @RateLimit on " + location + ": " + e.getMessage(), e);
		}
	}
	
	/**
	 * 알고리즘에 맞는 한도를 만든다.
	 * 
	 * @param type 한도를 적용할 알고리즘
	 * @param permits 허용할 요청 수
	 * @param period 허용량을 적용할 기간
	 * @param burst 버킷의 크기. 적지 않았으면 0이며 허용량과 같다.
	 * @throws IllegalArgumentException 값이 잘못된 경우
	 */
	public static Limit createLimit(RateLimitType type, long permits, Duration period, long burst) {
		if (burst != 0 && type != RateLimitType.TOKEN_BUCKET) {
			throw new IllegalArgumentException(
					"burst can only be used with TOKEN_BUCKET, but type is " + type);
		}
		return switch (type) {
				case FIXED_WINDOW -> Limit.fixedWindow(permits, period);
				case LEAKY_BUCKET -> Limit.leakyBucket(permits, period);
				case SLIDING_WINDOW_LOG -> Limit.slidingWindowLog(permits, period);
				case TOKEN_BUCKET -> burst == 0
						? Limit.tokenBucket(permits, period)
						: Limit.tokenBucket(permits, period, burst);
		};
	}
}
