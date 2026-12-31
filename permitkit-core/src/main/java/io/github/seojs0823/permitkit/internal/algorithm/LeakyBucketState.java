package io.github.seojs0823.permitkit.internal.algorithm;

import java.time.Instant;
import java.util.Objects;

/**
 * {@link LeakyBucket}의 불변 상태.
 *
 * @param nextAllowedAt 다음 요청을 허용할 수 있는 가장 이른 시각
 */
public record LeakyBucketState(Instant nextAllowedAt) {

	public LeakyBucketState {
		Objects.requireNonNull(nextAllowedAt, "nextAllowedAt");
	}
	
	public boolean isOpen(Instant now) {
		Objects.requireNonNull(now, "now");
		
		return !nextAllowedAt.isAfter(now);
	}
}
