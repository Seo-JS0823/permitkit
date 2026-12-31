package io.github.seojs0823.permitkit.spring;

import java.time.Duration;

/**
 * 한도를 넘어 메서드를 실행하지 않았음을 알린다.
 */
public final class RateLimitExceededException extends RateLimitException {

	private static final long serialVersionUID = 1L;
	
	private final Duration retryAfter;
	
	protected RateLimitExceededException(String policyName, Duration retryAfter) {
		super("rate limit exceeded for policy: " + policyName, policyName, null);
		this.retryAfter = retryAfter;
	}
	
	public Duration retryAfter() {
		return retryAfter;
	}
}
