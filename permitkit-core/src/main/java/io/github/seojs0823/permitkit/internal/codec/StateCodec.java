package io.github.seojs0823.permitkit.internal.codec;

/**
 * 알고리즘의 상태와 저장소에 보관할 바이트 배열을 상호 변환하는 코덱.
 * 
 * <p>저장소는 바이트의 내용으로 상태의 변경 여부를 판단한다. 따라서 같은 상태는 항상
 * 같은 바이트로 변환되어야 하며, 변환한 바이트를 복원하면 원래 상태와 같아야 한다.
 * 
 * <p>구현체는 상태를 가지지 않으므로 여러 스레드가 공유할 수 있다.
 * 
 * @param <S> 변환할 상태의 타입
 */
public interface StateCodec<S> {

	/**
	 * 상태를 바이트 배열로 직렬화한다.
	 * 
	 * @param state 직렬화할 상태
	 * @return 형식 버전으로 시작하는 바이트 배열
	 * @throws NullPointerException {@code state}가 {@code null}인 경우
	 */
	byte[] encode(S state);
	
	/**
	 * 바이트 배열에서 상태를 복원한다.
	 * 
	 * @param bytes {@link #encode}로 만든 바이트 배열
	 * @return 복원한 상태
	 * @throws NullPointerException {@code bytes}가 {@code null}인 경우
	 * @throws IllegalArgumentException 형식 버전을 알 수 없거나 길이가 맞지 않는 경우
	 */
	S decode(byte[] bytes);
}
