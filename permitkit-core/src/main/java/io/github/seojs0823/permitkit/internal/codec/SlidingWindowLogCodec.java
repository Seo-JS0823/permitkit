package io.github.seojs0823.permitkit.internal.codec;

import java.nio.ByteBuffer;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

import io.github.seojs0823.permitkit.internal.algorithm.SlidingWindowLogState;

/**
 * {@link SlidingWindowLogState}의 코덱.
 * 본문은 허용한 시각을 차례로 이어 붙인 것이다.
 * 
 * <p>시각 하나의 크기가 고정되어 있어 개수를 따로 기록하지 않는다.
 */
final class SlidingWindowLogCodec implements StateCodec<SlidingWindowLogState> {

	@Override
	public byte[] encode(SlidingWindowLogState state) {
		Objects.requireNonNull(state, "state");
		List<Instant> allowedAt = state.allowedAt();
		ByteBuffer buffer = StateFormat.newBuffer(allowedAt.size() * StateFormat.INSTANT_BYTES);
		for (Instant instant : allowedAt) {
			StateFormat.putInstant(buffer, instant);
		}
		return buffer.array();
	}

	@Override
	public SlidingWindowLogState decode(byte[] bytes) {
		ByteBuffer buffer = StateFormat.openBody(bytes);
		if (buffer.remaining() % StateFormat.INSTANT_BYTES != 0) {
			throw new IllegalArgumentException("state body is truncated: " + buffer.remaining());
		}
		
		List<Instant> allowedAt = new ArrayList<>();
		
		while(buffer.hasRemaining()) {
			allowedAt.add(StateFormat.getInstant(buffer));
		}
		
		return new SlidingWindowLogState(allowedAt);
	}

}
