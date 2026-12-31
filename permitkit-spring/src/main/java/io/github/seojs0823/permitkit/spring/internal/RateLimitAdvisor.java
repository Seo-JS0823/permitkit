package io.github.seojs0823.permitkit.spring.internal;

import java.util.function.Supplier;

import org.aopalliance.aop.Advice;
import org.springframework.aop.Pointcut;
import org.springframework.aop.support.AbstractPointcutAdvisor;
import org.springframework.aop.support.annotation.AnnotationMatchingPointcut;
import org.springframework.core.Ordered;

import io.github.seojs0823.permitkit.RateLimiters;
import io.github.seojs0823.permitkit.spring.RateLimit;

/**
 * {@link RateLimit}이 붙은 메서드에 {@link RateLimitInterceptor}를 적용하게 한다.
 */
public final class RateLimitAdvisor extends AbstractPointcutAdvisor {

	private static final long serialVersionUID = 1L;
	
	private final Pointcut pointcut;
	private final Advice advice;
	
	public RateLimitAdvisor(Supplier<RateLimiters> limiters) {
		this.pointcut = AnnotationMatchingPointcut.forMethodAnnotation(RateLimit.class);
		this.advice = new RateLimitInterceptor(limiters);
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
