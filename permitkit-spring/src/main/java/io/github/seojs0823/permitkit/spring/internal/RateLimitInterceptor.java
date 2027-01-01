package io.github.seojs0823.permitkit.spring.internal;

import java.lang.reflect.Method;
import java.time.Duration;
import java.util.Objects;
import java.util.function.Supplier;

import org.aopalliance.intercept.MethodInterceptor;
import org.aopalliance.intercept.MethodInvocation;
import org.springframework.aop.support.AopUtils;

import io.github.seojs0823.permitkit.RateLimitResult;
import io.github.seojs0823.permitkit.RateLimitResult.Outcome;
import io.github.seojs0823.permitkit.RateLimiter;
import io.github.seojs0823.permitkit.RateLimiters;
import io.github.seojs0823.permitkit.spring.RateLimit;
import io.github.seojs0823.permitkit.spring.RateLimitExceededException;
import io.github.seojs0823.permitkit.spring.RateLimitInterruptedException;
import io.github.seojs0823.permitkit.spring.RateLimitStoreException;

/**
 * {@link RateLimit}이 붙은 메서드를 실행하기 전에 한도를 판정한다.
 */
public final class RateLimitInterceptor implements MethodInterceptor {

	private final Supplier<RateLimiters> limiters;
	
	private final RateLimitKeyResolver keyResolver = new RateLimitKeyResolver();
	
	public RateLimitInterceptor(Supplier<RateLimiters> limiters) {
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
		RateLimiter limiter = limiters.get().get(policyName);
		
		String key = rateLimit.key().isEmpty()
				? null
				: keyResolver.resolve(rateLimit, method, invocation);
		RateLimitResult result = rateLimit.maxWait().isEmpty()
				? acquire(limiter, key)
				: acquireWithin(limiter, key, rateLimit);
		
		if (result.isAllowed()) {
			return invocation.proceed();
		}
		
		if (result.outcome() == Outcome.STORE_FAILURE) {
			throw new RateLimitStoreException(policyName, result.failureCause().orElse(null));
		}
		
		throw new RateLimitExceededException(policyName, result.retryAfter());
	}
	
	/**
	 * @param key 요청 키. 키 없는 요청이면 {@code null}
	 */
	private static RateLimitResult acquire(RateLimiter limiter, String key) {
		return key == null ? limiter.tryAcquire() : limiter.tryAcquire(key);
	}
	
	/**
	 * @param key 요청 키. 키 없는 요청이면 {@code null}
	 */
	private static RateLimitResult acquireWithin(RateLimiter limiter, String key, RateLimit rateLimit) {
		Duration maxWait = PeriodParser.parse(rateLimit.maxWait());
		try {
			return key == null ? limiter.tryAcquire(maxWait) : limiter.tryAcquire(key, maxWait);
		} catch (InterruptedException e) {
			Thread.currentThread().interrupt();
			throw new RateLimitInterruptedException(rateLimit.name(), e);
		}
	}
}
