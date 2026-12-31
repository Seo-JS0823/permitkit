package io.github.seojs0823.permitkit.spring;

import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * 메서드를 실행하기 전에 적용할 정책을 지정한다.
 * 
 * <p>한도를 넘으면 메서드를 실행하지 않고
 * {@link RateLimitExceededException}을 던진다.
 */
@Documented
@Target(ElementType.METHOD)
@Retention(RetentionPolicy.RUNTIME)
public @interface RateLimit {

	/** 적용할 정책의 이름 */
	String name();
}
