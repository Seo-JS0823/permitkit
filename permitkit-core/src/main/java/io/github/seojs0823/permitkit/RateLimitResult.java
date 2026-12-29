package io.github.seojs0823.permitkit;

import java.time.Duration;
import java.util.Objects;
import java.util.Optional;

/**
 * 요청 하나를 판정한 결과.
 *
 * <p>요청을 처리해도 되는지는 {@link #isAllowed()}로, 그렇게 정해진 이유는
 * {@link #outcome()}으로 확인한다. 저장소 장애 시 허용하도록 설정했다면 허용된 요청의
 * 이유가 {@link Outcome#STORE_FAILURE}일 수 있으므로 둘은 항상 같은 뜻이 아니다.
 *
 * <p>불변 객체이므로 여러 스레드가 공유할 수 있다.
 *
 * @see RateLimiter
 */
public final class RateLimitResult {
	
	/**
	 * 결과가 정해진 이유.
	 */
	public enum Outcome {
		
		/**
		 * 한도 안의 요청이라 허용
		 */
		ALLOWED,
		
		/**
		 * 한도를 초과하여 거부
		 */
		REJECTED,
		
		/**
		 * 저장소 장애로 판정하지 못해
		 * {@link OnStoreFailure} 설정에 따라 처리
		 */
		STORE_FAILURE
	}
	
	private final Outcome outcome;
	private final boolean allowed;
	private final Duration retryAfter;
	private final Throwable failureCause;
	
	private RateLimitResult(Outcome outcome, boolean allowed, Duration retryAfter, Throwable failureCause) {
		this.outcome = Objects.requireNonNull(outcome, "outcome");
		this.allowed = allowed;
		this.retryAfter = Objects.requireNonNull(retryAfter, "retryAfter");
		this.failureCause = failureCause;
	}
	
	/**
	 * 한도 안의 요청을 허용한 결과를 만든다.
	 */
	public static RateLimitResult allowed() {
		return new RateLimitResult(Outcome.ALLOWED, true, Duration.ZERO, null);
	}
	
	/**
	 * 한도를 초과한 요청을 거부한 결과를 만든다.
	 * 
	 * @param retryAfter 다시 시도할 수 있을 때까지 남은 시간
	 * @throws NullPointerException {@code retryAfter}가 {@code null}인 경우
	 */
	public static RateLimitResult rejected(Duration retryAfter) {
		return new RateLimitResult(Outcome.REJECTED, false, retryAfter, null);
	}
	
	/**
	 * 저장소 장애로 판정하지 못한 결과를 만든다.
	 * 
	 * @param onStoreFailure 요청을 허용할지 거부할지 정한 설정
	 * @param cause 장애의 원인
	 * @throws NullPointerException 인자가 {@code null}인 경우
	 */
	public static RateLimitResult storeFailure(OnStoreFailure onStoreFailure, Throwable cause) {
		Objects.requireNonNull(onStoreFailure, "onStoreFailure");
		Objects.requireNonNull(cause, "cause");
		return new RateLimitResult(Outcome.STORE_FAILURE, onStoreFailure == OnStoreFailure.ALLOW, Duration.ZERO, cause);
	}
	
	public boolean isAllowed() {
		return allowed;
	}
	
	public Outcome outcome() {
		return outcome;
	}
	
	public Duration retryAfter() {
		return retryAfter;
	}
	
	public Optional<Throwable> failureCause() {
		return Optional.ofNullable(failureCause);
	}
}
