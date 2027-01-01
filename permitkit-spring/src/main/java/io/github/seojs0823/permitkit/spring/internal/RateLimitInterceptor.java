package io.github.seojs0823.permitkit.spring.internal;

import java.lang.reflect.Method;
import java.time.Duration;
import java.util.Objects;
import java.util.function.Function;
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
import io.github.seojs0823.permitkit.spring.RateLimitKeyException;
import io.github.seojs0823.permitkit.spring.RateLimitKeyGenerator;
import io.github.seojs0823.permitkit.spring.RateLimitStoreException;

/**
 * {@link RateLimit}이 붙은 메서드를 실행하기 전에 한도를 판정한다.
 */
public final class RateLimitInterceptor implements MethodInterceptor {

	private final Supplier<RateLimiters> limiters;
	
	private final Function<String, RateLimitKeyGenerator> keyGenerators;
	
	private final RateLimitKeyResolver keyResolver = new RateLimitKeyResolver();
	
	/** {@link RateLimit#keyGenerator()}를 쓰지 않을 때 사용한다. */
	public RateLimitInterceptor(Supplier<RateLimiters> limiters) {
		this(limiters, name -> {
			throw new IllegalArgumentException("key generators are not supported: " + name);
		});
	}
	
	/**
	 * @param limiters 정책의 이름으로 {@code RateLimiter}를 찾을 곳
	 * @param keyGenerators 빈의 이름으로 키 생성기를 찾는 방법
	 */
	public RateLimitInterceptor(Supplier<RateLimiters> limiters,
			Function<String, RateLimitKeyGenerator> keyGenerators) {
		this.limiters = Objects.requireNonNull(limiters, "limiters");
		this.keyGenerators = Objects.requireNonNull(keyGenerators, "keyGenerators");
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
		
		String key = resolveKey(rateLimit, method, invocation);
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
	 * @return 요청 키. 키를 지정하지 않았으면 {@code null}
	 */
	private String resolveKey(RateLimit rateLimit, Method method, MethodInvocation invocation) {
		if (!rateLimit.keyGenerator().isEmpty()) {
			return generateKey(rateLimit, method, invocation);
		}
		if (!rateLimit.key().isEmpty()) {
			return keyResolver.resolve(rateLimit, method, invocation);
		}
		return null;
	}
	
	private String generateKey(RateLimit rateLimit, Method method, MethodInvocation invocation) {
		String source = "keyGenerator: " + rateLimit.keyGenerator();
		RateLimitKeyGenerator generator = keyGenerators.apply(rateLimit.keyGenerator());
		
		String key;
		try {
			key = generator.generate(method, invocation.getArguments());
		} catch (RuntimeException e) {
			throw new RateLimitKeyException(rateLimit.name(), source, e);
		}
		
		if (key == null || key.isEmpty()) {
			throw new RateLimitKeyException(rateLimit.name(), source, null);
		}
		return key;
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
			// 인터럽트를 삼키지 않고, 호출한 쪽이 알 수 있게 되돌려 놓는다.
			Thread.currentThread().interrupt();
			throw new RateLimitInterruptedException(rateLimit.name(), e);
		}
	}
}
