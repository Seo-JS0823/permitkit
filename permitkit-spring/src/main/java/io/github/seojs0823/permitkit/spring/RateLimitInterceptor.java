package io.github.seojs0823.permitkit.spring;

import java.lang.reflect.Method;
import java.util.Objects;

import org.aopalliance.intercept.MethodInterceptor;
import org.aopalliance.intercept.MethodInvocation;
import org.springframework.aop.support.AopUtils;

import io.github.seojs0823.permitkit.RateLimitResult;
import io.github.seojs0823.permitkit.RateLimiters;
import io.github.seojs0823.permitkit.RateLimitResult.Outcome;

/**
 * {@link RateLimit}이 붙은 메서드를 실행하기 전에 한도를 판정한다.
 */
public final class RateLimitInterceptor implements MethodInterceptor {

	private final RateLimiters limiters;
	
	public RateLimitInterceptor(RateLimiters limiters) {
		this.limiters = Objects.requireNonNull(limiters, "limiters");
	}

	@Override
	public Object invoke(MethodInvocation invocation) throws Throwable {
		Method method = AopUtils.getMostSpecificMethod(
				invocation.getMethod(), invocation.getThis().getClass());
		RateLimit rateLimit = method.getAnnotation(RateLimit.class);
		if (rateLimit == null) {
			return invocation.proceed();
		}
		
		String policyName = rateLimit.name();
		RateLimitResult result = limiters.get(policyName).tryAcquire();
		
		if (result.isAllowed()) {
			return invocation.proceed();
		}
		
		if (result.outcome() == Outcome.STORE_FAILURE) {
			throw new RateLimitStoreException(policyName, result.failureCause().orElse(null));
		}
		
		throw new RateLimitExceededException(policyName, result.retryAfter());
	}
}
