package io.github.seojs0823.permitkit.spring;

/**
 * {@link RateLimit}을 적용한 메서드를 실행하지 못했을 때 던지는 예외의 상위 타입
 */
public abstract class RateLimitException extends RuntimeException {

	private static final long serialVersionUID = 1L;
	
	private final String policyName;
	
	protected RateLimitException(String message, String policyName, Throwable cause) {
		super(message, cause);
		this.policyName = policyName;
	}
	
	public String policyName() {
		return policyName;
	}
}
