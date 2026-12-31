package io.github.seojs0823.permitkit.internal.codec;

import java.nio.ByteBuffer;
import java.util.Objects;

import io.github.seojs0823.permitkit.internal.algorithm.LeakyBucketState;

/**
 * {@link LeakyBucketState}의 코덱.
 * 본문은 다음 가능 시각 하나
 */
final class LeakyBucketCodec implements StateCodec<LeakyBucketState> {

	private static final int BODY_BYTES = StateFormat.INSTANT_BYTES;

	@Override
	public byte[] encode(LeakyBucketState state) {
		Objects.requireNonNull(state, "state");
		ByteBuffer buffer = StateFormat.newBuffer(BODY_BYTES);
		StateFormat.putInstant(buffer, state.nextAllowedAt());
		return buffer.array();
	}

	@Override
	public LeakyBucketState decode(byte[] bytes) {
		ByteBuffer buffer = StateFormat.openBody(bytes, BODY_BYTES);
		return new LeakyBucketState(StateFormat.getInstant(buffer));
	}
}
