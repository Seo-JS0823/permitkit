package io.github.seojs0823.permitkit.internal.codec;

import java.nio.ByteBuffer;
import java.util.Objects;

import io.github.seojs0823.permitkit.internal.algorithm.TokenBucketState;

/**
 * {@link TokenBucketState}의 코덱.
 * 본문은 토큰 수, 마지막으로 채운 시각 순서다.
 */
final class TokenBucketCodec implements StateCodec<TokenBucketState> {

	private static final int BODY_BYTES = Long.BYTES + StateFormat.INSTANT_BYTES;

	@Override
	public byte[] encode(TokenBucketState state) {
		Objects.requireNonNull(state, "state");
		ByteBuffer buffer = StateFormat.newBuffer(BODY_BYTES);
		buffer.putLong(state.tokens());
		StateFormat.putInstant(buffer, state.refilledAt());
		return buffer.array();
	}

	@Override
	public TokenBucketState decode(byte[] bytes) {
		ByteBuffer buffer = StateFormat.openBody(bytes, BODY_BYTES);
		return new TokenBucketState(buffer.getLong(), StateFormat.getInstant(buffer));
	}
	
	
}
