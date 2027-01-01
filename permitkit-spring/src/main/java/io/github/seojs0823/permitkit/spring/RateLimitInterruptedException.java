package io.github.seojs0823.permitkit.spring;

/**
 * 한도가 풀리기를 기다리는 중에 인터럽트되어 메서드를 실행하지 않았음을 알린다.
 * 
 * <p>던지기 전에 스레드의 인터럽트 상태를 되돌려 놓는다.
 */
public final class RateLimitInterruptedException extends RateLimitException {

	private static final long serialVersionUID = 1L;
	
	public RateLimitInterruptedException(String policyName, InterruptedException cause) {
		super("interrupted while waiting for rate limit policy: " + policyName, policyName, cause);
	}
}
