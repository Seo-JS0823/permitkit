package io.github.seojs0823.permitkit.spring;

/**
 * {@link RateLimit}의 설정이 잘못되었음을 알린다.
 */
public final class RateLimitConfigurationException extends RuntimeException {

	private static final long serialVersionUID = 1L;
	
	public RateLimitConfigurationException(String message, Throwable cause) {
		super(message, cause);
	}
}
