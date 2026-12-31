package io.github.seojs0823.permitkit.internal.algorithm;

import java.time.Instant;
import java.util.Objects;

/**
 * {@link TokenBucket}의 불변 상태.
 *
 * @param tokens     {@code refilledAt} 시점까지 보충하고 남은 토큰 수
 * @param refilledAt 토큰 보충을 반영한 마지막 시각. 자투리 시간을 보존하기 위해 실제
 *                   판정 시각보다 이를 수 있다
 */
public record TokenBucketState(long tokens, Instant refilledAt) {

	public TokenBucketState {
		Objects.requireNonNull(refilledAt, "refilledAt");
	}
	
	public TokenBucketState useOne() {
		return new TokenBucketState(tokens - 1, refilledAt);
	}
}
