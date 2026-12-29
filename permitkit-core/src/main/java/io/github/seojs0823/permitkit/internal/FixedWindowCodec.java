package io.github.seojs0823.permitkit.internal;

import java.nio.ByteBuffer;
import java.util.Objects;

/**
 * {@link FixedWindowCodec}의 코덱.
 * 본문은 윈도우 시작 시각, 사용량 순서
 */
final class FixedWindowCodec implements StateCodec<FixedWindowState> {

	private static final int BODY_BYTES = StateFormat.INSTANT_BYTES + Long.BYTES;

	@Override
	public byte[] encode(FixedWindowState state) {
		Objects.requireNonNull(state, "state");
		ByteBuffer buffer = StateFormat.newBuffer(BODY_BYTES);
		StateFormat.putInstant(buffer, state.windowStart());
		buffer.putLong(state.used());
		return buffer.array();
	}

	@Override
	public FixedWindowState decode(byte[] bytes) {
		ByteBuffer buffer = StateFormat.openBody(bytes, BODY_BYTES);
		
		return new FixedWindowState(StateFormat.getInstant(buffer), buffer.getLong());
	}
}
