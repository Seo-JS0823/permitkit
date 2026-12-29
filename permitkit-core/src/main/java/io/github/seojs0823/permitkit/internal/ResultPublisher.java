package io.github.seojs0823.permitkit.internal;

import java.lang.System.Logger;
import java.lang.System.Logger.Level;
import java.time.Duration;
import java.util.List;
import java.util.Objects;

import io.github.seojs0823.permitkit.RateLimitListener;
import io.github.seojs0823.permitkit.RateLimitResult;

/**
 * 정책 하나의 판정 결과를 등록된 모든 {@link RateLimitListener}에 전달한다.
 * 
 * <p>리스너의 예외는 로그로만 남긴다. 판정이나 다른 리스너에는 영향을 주지 않는다.
 */
public final class ResultPublisher {

	private static final Logger LOGGER = System.getLogger(ResultPublisher.class.getName());
	
	private final String policyName;
	private final List<RateLimitListener> listeners;
	
	/**
	 * @param policyName 정책의 이름
	 * @param listeners 결과를 전달할 순서대로 담은 리스너
	 */
	public ResultPublisher(String policyName, List<RateLimitListener> listeners) {
		this.policyName = Objects.requireNonNull(policyName, "policyName");
		this.listeners = List.copyOf(listeners);
	}
	
	void publish(RateLimitResult result, Duration waited) {
		for (RateLimitListener listener : listeners) {
			try {
				listener.onResult(policyName, result, waited);
			} catch (RuntimeException e) {
				LOGGER.log(Level.WARNING, "rate limit listener failed for policy: " + policyName, e);
			}
		}
	}
}
