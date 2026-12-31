package io.github.seojs0823.permitkit.internal.algorithm;

import java.time.Duration;
import java.time.Instant;
import java.util.Objects;

import io.github.seojs0823.permitkit.Limit;

/**
 * 슬라이딩 윈도우 로그 {@link Algorithm} 구현체.
 *
 * <p>판정할 때마다 기간을 벗어난 기록을 버리므로, 상태에는 허용량보다 많은 기록이 남지
 * 않는다.
 */
public final class SlidingWindowLog implements Algorithm<SlidingWindowLogState> {

	private final Limit limit;
	
	public SlidingWindowLog(Limit limit) {
		this.limit = Objects.requireNonNull(limit, "limit");
	}
	
	@Override
	public SlidingWindowLogState initialState(Instant now) {
		Objects.requireNonNull(now, "now");
		return SlidingWindowLogState.empty();
	}

	@Override
	public Decision<SlidingWindowLogState> decide(SlidingWindowLogState current, Instant now) {
		SlidingWindowLogState state = current.removeUntil(now.minus(limit.period()));
		
		if (state.count() < limit.permits()) {
			return Decision.allow(state.add(now));
		}
		
		// 가장 오래된 기록이 기간을 벗어나야 한 자리가 빈다.
		Instant nextSlotAt = state.oldest().plus(limit.period());
		return Decision.reject(state, Duration.between(now, nextSlotAt));
	}

	/**
	 * {@inheritDoc}
	 *
	 * <p>가장 최근 기록까지 기간을 벗어나면 남는 기록이 없다. 기록이 없는 상태는 언제
	 * 삭제해도 되므로 {@link Instant#MIN}을 반환한다.
	 */
	@Override
	public Instant expiresAt(SlidingWindowLogState state) {
		Objects.requireNonNull(state, "state");
		if (state.count() == 0) {
			return Instant.MIN;
		}
		return state.newest().plus(limit.period());
	}

}
