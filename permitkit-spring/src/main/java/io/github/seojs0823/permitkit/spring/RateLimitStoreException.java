package io.github.seojs0823.permitkit.spring;

/**
 * 저장소 장애로 판정하지 못해 메서드를 실행하지 않았음을 알린다.
 */
public final class RateLimitStoreException extends RateLimitException {

	private static final long serialVersionUID = 1L;
	
	public RateLimitStoreException(String policyName, Throwable cause) {
		super("rate limit store failed for policy: " + policyName, policyName, cause);
	}
}
