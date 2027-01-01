package io.github.seojs0823.permitkit.spring.internal;

import java.util.function.Function;
import java.util.function.Supplier;

import org.aopalliance.aop.Advice;
import org.springframework.aop.Pointcut;
import org.springframework.aop.support.AbstractPointcutAdvisor;
import org.springframework.aop.support.annotation.AnnotationMatchingPointcut;
import org.springframework.core.Ordered;

import io.github.seojs0823.permitkit.RateLimiters;
import io.github.seojs0823.permitkit.spring.RateLimit;
import io.github.seojs0823.permitkit.spring.RateLimitKeyGenerator;

/**
 * {@link RateLimit}이 붙은 메서드에 {@link RateLimitInterceptor}를 적용하게 한다.
 */
public final class RateLimitAdvisor extends AbstractPointcutAdvisor {

	private static final long serialVersionUID = 1L;
	
	private final Pointcut pointcut;
	private final Advice advice;
	
	/** {@link RateLimit#keyGenerator()}를 쓰지 않을 때 사용한다. */
	public RateLimitAdvisor(Supplier<RateLimiters> limiters) {
		this(new RateLimitInterceptor(limiters));
	}
	
	/**
	 * @param limiters 정책의 이름으로 {@code RateLimiter}를 찾을 곳
	 * @param keyGenerators 빈의 이름으로 키 생성기를 찾는 방법
	 */
	public RateLimitAdvisor(Supplier<RateLimiters> limiters,
			Function<String, RateLimitKeyGenerator> keyGenerators) {
		this(new RateLimitInterceptor(limiters, keyGenerators));
	}
	
	private RateLimitAdvisor(RateLimitInterceptor interceptor) {
		this.pointcut = AnnotationMatchingPointcut.forMethodAnnotation(RateLimit.class);
		this.advice = interceptor;
		setOrder(Ordered.LOWEST_PRECEDENCE - 100);
	}

	@Override
	public Pointcut getPointcut() {
		return pointcut;
	}

	@Override
	public Advice getAdvice() {
		return advice;
	}
	
	
}
