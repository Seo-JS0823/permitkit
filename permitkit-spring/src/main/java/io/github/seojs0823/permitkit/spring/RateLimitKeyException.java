package io.github.seojs0823.permitkit.spring;

/**
 * 한도를 적용할 키를 구하지 못해 메서드를 실행하지 않았음을 알린다.
 */
public final class RateLimitKeyException extends RateLimitException {

	private static final long serialVersionUID = 1L;
	
	public RateLimitKeyException(String policyName, String expression, Throwable cause) {
		super("cannot resolve rate limit key for policy: " + policyName + ", expression: " + expression, policyName, cause);
	}
}
