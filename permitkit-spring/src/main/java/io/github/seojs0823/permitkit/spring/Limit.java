package io.github.seojs0823.permitkit.spring;

import java.lang.annotation.Documented;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

import io.github.seojs0823.permitkit.RateLimitType;

/**
 * {@link RateLimit#limits()}에 적는 한도 하나.
 */
@Documented
@Target({})
@Retention(RetentionPolicy.RUNTIME)
public @interface Limit {

	/**
	 * {@link #period()} 동안 허용할 요청 수.
	 * 정확한 의미는 {@link #type()}에 따라 다르다.
	 */
	long permits();
	
	/**
	 * 허용량을 적용할 기간. {@code "1s"}, {@code "1m"}, {@code "1d"}처럼 쓴다.
	 */
	String period();
	
	/**
	 * 한도를 적용할 알고리즘.
	 */
	RateLimitType type() default RateLimitType.TOKEN_BUCKET;
	
	/**
	 * 토큰 버킷이 한꺼번에 허용할 최대 요청 수. 다른 알고리즘에는 적을 수 없다.
	 * 
	 * <p>지정하지 않으면 {@link #permits()}와 같다.
	 */
	long burst() default 0;
}
