package io.github.seojs0823.permitkit.internal.algorithm;

import java.time.Duration;
import java.time.Instant;
import java.util.Objects;

import io.github.seojs0823.permitkit.Limit;

/**
 * 리키 버킷 {@link Algorithm} 구현체.
 *
 * <p>대기열 없이 다음 허용 시각만 계산한다. 거부된 요청은 이 시각을 미루지 않으므로,
 * 반복해서 시도해도 대기 시간이 늘어나지 않는다.
 */
public final class LeakyBucket implements Algorithm<LeakyBucketState> {

	/**
	 * 허용한 요청 사이의 최소 간격. 내림하면 한도를 초과할 수 있어 나노초 단위로 올림한다.
	 */
	private final Duration interval;
	
	public LeakyBucket(Limit limit) {
		Objects.requireNonNull(limit, "limit");
		
		this.interval = limit.period()
				.plusNanos(limit.permits() - 1)
				.dividedBy(limit.permits());
	}
	
	@Override
	public LeakyBucketState initialState(Instant now) {
		Objects.requireNonNull(now, "now");
		return new LeakyBucketState(now);
	}

	@Override
	public Decision<LeakyBucketState> decide(LeakyBucketState current, Instant now) {
		Objects.requireNonNull(current, "current");
		Objects.requireNonNull(now, "now");
		
		if (current.isOpen(now)) {
			return Decision.allow(new LeakyBucketState(now.plus(interval)));
		}
		
		return Decision.reject(current, Duration.between(now, current.nextAllowedAt()));
	}

	/**
	 * {@inheritDoc}
	 *
	 * <p>다음 허용 시각이 되면 초기 상태와 마찬가지로 즉시 허용한다.
	 */
	@Override
	public Instant expiresAt(LeakyBucketState state) {
		Objects.requireNonNull(state, "state");
		return state.nextAllowedAt();
	}

}
