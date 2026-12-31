package io.github.seojs0823.permitkit.internal.algorithm;

import java.time.Duration;
import java.time.Instant;
import java.util.Objects;

import io.github.seojs0823.permitkit.Limit;

/**
 * 토큰 버킷 {@link Algorithm} 구현체.
 *
 * <p>주기적으로 토큰을 채우는 스레드를 두지 않고, 판정할 때 지난 시간만큼 한꺼번에
 * 보충한다.
 */
public final class TokenBucket implements Algorithm<TokenBucketState> {
	
	private final Limit limit;

	public TokenBucket(Limit limit) {
		this.limit = Objects.requireNonNull(limit, "limit");
	}
	
	@Override
	public TokenBucketState initialState(Instant now) {
		Objects.requireNonNull(now, "now");
		return new TokenBucketState(limit.permits(), now);
	}

	@Override
	public Decision<TokenBucketState> decide(TokenBucketState current, Instant now) {
		Objects.requireNonNull(current, "current");
		Objects.requireNonNull(now, "now");
		
		TokenBucketState state = refill(current, now);
		
		if (state.tokens() >= 1) {
			return Decision.allow(state.useOne());
		}
		
		Instant nextTokenAt = state.refilledAt().plus(timeToFill(1));
		return Decision.reject(state, Duration.between(now, nextTokenAt));
	}
	
	/**
	 * {@inheritDoc}
	 *
	 * <p>모자란 토큰이 모두 채워지면 가득 찬 초기 상태와 같다.
	 */
	@Override
	public Instant expiresAt(TokenBucketState state) {
		Objects.requireNonNull(state, "state");
		long missing = limit.permits() - state.tokens();
		return state.refilledAt().plus(timeToFill(missing));
	}

	/**
	 * 마지막 보충 이후 지난 시간만큼 토큰을 채운 상태를 계산한다.
	 *
	 * <p>토큰 하나를 채우지 못한 자투리 시간을 잃지 않도록, 보충 시각을 현재 시각이 아니라
	 * 채운 토큰만큼만 앞으로 옮긴다.
	 */
	private TokenBucketState refill(TokenBucketState state, Instant now) {
		if (state.tokens() > limit.permits()) {
			state = new TokenBucketState(limit.permits(), state.refilledAt());
		}
		
		// 동시 요청에서는 다른 스레드가 더 늦은 시각의 상태를 먼저 저장할 수 있다.
		if (!now.isAfter(state.refilledAt())) {
			return state;
		}
		
		Duration elapsed = Duration.between(state.refilledAt(), now);
		long newTokens = elapsed.multipliedBy(limit.permits()).dividedBy(limit.period());
		
		if (state.tokens() + newTokens >= limit.permits()) {
			return initialState(now);
		}
		
		return new TokenBucketState(state.tokens() + newTokens, state.refilledAt().plus(timeToFill(newTokens)));
	}
	
	/**
	 * 토큰 {@code count}개를 채우는 데 걸리는 시간을 계산한다. 내림하면 토큰이 일찍 채워져
	 * 한도를 초과할 수 있으므로 나노초 단위로 올림한다.
	 */
	private Duration timeToFill(long count) {
		return limit.period()
				.multipliedBy(count)
				.plusNanos(limit.permits() - 1)
				.dividedBy(limit.permits());
	}
}
