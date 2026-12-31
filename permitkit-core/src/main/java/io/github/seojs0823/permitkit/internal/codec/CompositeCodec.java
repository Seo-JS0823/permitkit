package io.github.seojs0823.permitkit.internal.codec;

import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

import io.github.seojs0823.permitkit.internal.algorithm.CompositeState;

/**
 * {@link CompositeState}의 코덱.
 * 본문은 각 상태의 길이와 바이트를 차례로 이어 붙인 것이다.
 * 
 * <p>각 상태의 변환은 생성자로 받은 코덱에 맡긴다. 코덱의 순서는 상태의 순서와 같아야
 * 한다. 본문에는 상태의 종류를 기록하지 않으므로, 순서가 달라진 것을 항상 알아낼 수는 없다.
 */
final class CompositeCodec implements StateCodec<CompositeState> {

	private final List<StateCodec<Object>> codecs;
	
	CompositeCodec(List<StateCodec<?>> codecs) {
		Objects.requireNonNull(codecs, "codecs");
		if (codecs.isEmpty()) {
			throw new IllegalArgumentException("codecs must not be empty");
		}
		
		List<StateCodec<Object>> copied = new ArrayList<>();
		for (StateCodec<?> codec : codecs) {
			copied.add(withObjectState(codec));
		}
		this.codecs = List.copyOf(copied);
	}
	
	@SuppressWarnings("unchecked")
	private static StateCodec<Object> withObjectState(StateCodec<?> codec) {
		return (StateCodec<Object>) codec;
	}

	@Override
	public byte[] encode(CompositeState state) {
		Objects.requireNonNull(state, "state");
		List<Object> states = state.states();
		if (states.size() != codecs.size()) {
			throw new IllegalArgumentException("state count must be " + codecs.size() + ": " + states.size());
		}
		
		List<byte[]> parts = new ArrayList<>();
		int bodyBytes = 0;
		for (int i = 0; i < codecs.size(); i++) {
			byte[] part = codecs.get(i).encode(states.get(i));
			parts.add(part);
			bodyBytes += Integer.BYTES + part.length;
		}
		
		ByteBuffer buffer = StateFormat.newBuffer(bodyBytes);
		for (byte[] part : parts) {
			buffer.putInt(part.length);
			buffer.put(part);
		}
		return buffer.array();
	}

	@Override
	public CompositeState decode(byte[] bytes) {
		ByteBuffer buffer = StateFormat.openBody(bytes);
		
		List<Object> states = new ArrayList<>();
		for (StateCodec<Object> codec : codecs) {
			states.add(codec.decode(readPart(buffer)));
		}
		
		if (buffer.hasRemaining()) {
			throw new IllegalArgumentException("unexpected trailing bytes: " + buffer.remaining());
		}
		
		return new CompositeState(states);
	}
	
	/**
	 * 길이를 읽고, 그 길이만큼의 바이트를 잘라 낸다.
	 * 
	 * @throws IllegalArgumentException 바이트가 모자라거나 길이가 올바르지 않은 경우
	 */
	private static byte[] readPart(ByteBuffer buffer) {
		if (buffer.remaining() < Integer.BYTES) {
			throw new IllegalArgumentException("state body is truncated: " + buffer.remaining());
		}
		int length = buffer.getInt();
		
		if (length < 0 || buffer.remaining() < length) {
			throw new IllegalArgumentException("invalid state length: " + length);
		}
		
		byte[] part = new byte[length];
		buffer.get(part);
		return part;
	}
	
}
