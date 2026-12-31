package io.github.seojs0823.permitkit.internal.codec;

import java.nio.ByteBuffer;
import java.time.Instant;
import java.util.Objects;

/**
 * 모든 {@link StateCodec}이 공유하는 바이트 형식의 규칙.
 * 
 * <p>첫 바이트는 형식 버전이고 그 뒤에 본문이 이어진다.
 * 본문의 구성은 코덱이 정한다.
 */
final class StateFormat {

	/**
	 * 초 8바이트와 나노초 4바이트로 이루어진 시각 하나의 크기.
	 */
	static final int INSTANT_BYTES = Long.BYTES + Integer.BYTES;
	
	// 본문의 구성을 바꿀 때마다 1씩 올린다.
	private static final byte VERSION = 1;
	
	private StateFormat() {}
	
	/**
	 * 형식 버전을 기록한 버퍼를 만든다. 이어서 본문을 기록하면 된다.
	 */
	static ByteBuffer newBuffer(int bodyBytes) {
		return ByteBuffer.allocate(Byte.BYTES + bodyBytes).put(VERSION);
	}
		
	/**
	 * 형식 버전을 확인하고, 본문의 첫 바이트를 가리키는 버퍼를 돌려준다.
	 * 
	 * @throws IllegalArgumentException 비어 있거나 형식 버전을 알 수 없는 경우
	 */
	static ByteBuffer openBody(byte[] bytes) {
		Objects.requireNonNull(bytes, "bytes");
		if (bytes.length == 0) {
			throw new IllegalArgumentException("state must not be empty");
		}
		
		ByteBuffer buffer = ByteBuffer.wrap(bytes);
		byte version = buffer.get();
		if (version != VERSION) {
			throw new IllegalArgumentException("unknown state version: " + version);
		}
		return buffer;
	}
	
	/**
	 * 본문의 길이까지 확인하는 {@link #openBody(byte[])}. 길이가 고정된 상태에 쓴다.
	 * 
	 * @throws IllegalArgumentException 본문의 길이가 {@code bodyBytes}와 다른 경우
	 */
	static ByteBuffer openBody(byte[] bytes, int bodyBytes) {
		ByteBuffer buffer = openBody(bytes);
		if (buffer.remaining() != bodyBytes) {
			throw new IllegalArgumentException("state body must be " + bodyBytes + " bytes: " + buffer.remaining());
		}
		return buffer;
	}
	
	static void putInstant(ByteBuffer buffer, Instant instant) {
		buffer.putLong(instant.getEpochSecond());
		buffer.putInt(instant.getNano());
	}
	
	static Instant getInstant(ByteBuffer buffer) {
		long seconds = buffer.getLong();
		int nanos = buffer.getInt();
		return Instant.ofEpochSecond(seconds, nanos);
	}
}
