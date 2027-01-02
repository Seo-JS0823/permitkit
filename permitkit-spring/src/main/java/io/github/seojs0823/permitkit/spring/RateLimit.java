package io.github.seojs0823.permitkit.spring;

import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

import io.github.seojs0823.permitkit.RateLimitType;

/**
 * 메서드를 실행하기 전에 적용할 정책을 지정한다.
 * 
 * <p>한도를 넘으면 메서드를 실행하지 않고
 * {@link RateLimitExceededException}을 던진다.
 * 
 * <p>다른 빈에서 호출할 때만 적용된다. 같은 객체에서 {@code this}로 부르면 적용되지 않는다.
 * 
 * <p>실제로 실행할 구현 클래스의 메서드에 붙인다. 인터페이스나 부모 클래스의 메서드에만
 * 있으면 적용할 수 없으므로 애플리케이션을 시작하지 않는다.
 */
@Documented
@Target(ElementType.METHOD)
@Retention(RetentionPolicy.RUNTIME)
public @interface RateLimit {

	/** 적용할 정책의 이름 */
	String name();
	
	/**
	 * 한도를 따로 적용할 대상을 구한다.
	 * 
	 * <p>지정하지 않으면 모든 호출이 한도 하나를 함께 쓴다.
	 */
	String key() default "";
	
	/**
	 * {@link #period()} 동안 허용할 요청 수. 정확한 의미는 {@link #type()}에 따라 다르다.
	 */
	long permits() default 0;
	
	/**
	 * 허용량을 적용할 기간.
	 * {@code "500ms"}, {@code "1s"}, {@code "1m"}, {@code "1h"}, {@code "1d"}처럼 쓴다.
	 */
	String period() default "";
	
	/** 한도를 적용할 알고리즘. */
	RateLimitType type() default RateLimitType.TOKEN_BUCKET;
	
	/**
	 * 함께 적용할 한도 목록. 모두 지켜야 실행한다.
	 * 
	 * <p>{@link #permits()}, {@link #period()}, {@link #burst()}와 함께 적을 수 없다.
	 */
	Limit[] limits() default {};
	
	/**
	 * 한도를 넘었을 때 기다릴 수 있는 최대 시간. {@code "500ms"}, {@code "2s"}처럼 쓴다.
	 * 
	 * <p>지정하지 않으면 기다리지 않고 바로 거부한다. 기다리는 동안 요청을 처리하는 스레드를
	 * 차단한다.
	 */
	String maxWait() default "";
	
	/**
	 * 키를 구할 {@link RateLimitKeyGenerator} 빈의 이름.
	 * 
	 * <p>{@link #key()}와 함께 적을 수 없다.
	 */
	String keyGenerator() default "";
	
	/**
	 * 토큰 버킷이 한꺼번에 허용할 최대 요청 수. 다른 알고리즘에는 적을 수 없다.
	 *
	 * <p>지정하지 않으면 {@link #permits()}와 같다.
	 */
	long burst() default 0;
}
