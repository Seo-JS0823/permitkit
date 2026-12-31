package io.github.seojs0823.permitkit.internal.algorithm;

import java.time.Duration;
import java.time.Instant;
import java.util.Objects;

import io.github.seojs0823.permitkit.Limit;

/**
 * 고정 윈도우 {@link Algorithm} 구현체.
 *
 * <p>윈도우를 벽시계의 정각에 맞추지 않고 키의 첫 요청에서 시작하므로, 모든 키의 한도가
 * 같은 순간에 초기화되지 않는다.
 */
public final class FixedWindow implements Algorithm<FixedWindowState> {

	private final Limit limit;
	
	public FixedWindow(Limit limit) {
		this.limit = Objects.requireNonNull(limit, "limit");
	}
	
	@Override
	public FixedWindowState initialState(Instant now) {
		Objects.requireNonNull(now, "now");
		return FixedWindowState.startingAt(now);
	}
	
	@Override
	public Decision<FixedWindowState> decide(FixedWindowState current, Instant now) {
		Objects.requireNonNull(current, "current");
		Objects.requireNonNull(now, "now");
		
		FixedWindowState state = current.isExpired(limit.period(), now)
				? initialState(now)
				: current;
		
		if (limit.permits() > state.used()) {
			return Decision.allow(state.useOne());
		}
		
		Duration retryAfter = Duration.between(now, state.windowEnd(limit.period()));
		return Decision.reject(state, retryAfter);
	}

	/**
	 * {@inheritDoc}
	 *
	 * <p>윈도우가 끝나면 횟수를 새로 세므로 이전 상태가 필요 없다.
	 */
	@Override
	public Instant expiresAt(FixedWindowState state) {
		Objects.requireNonNull(state, "state");
		return state.windowEnd(limit.period());
	}
}
