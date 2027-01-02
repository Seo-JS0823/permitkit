package io.github.seojs0823.permitkit.internal;

/**
 * 저장소의 대답을 기다리다가 요청이 정한 최대 대기 시간이 끝났음을 알리는 예외.
 * 
 * <p>저장소의 장애가 아니므로 {@link StoreFailureException}과 구분
 */
final class WaitExpiredException extends RuntimeException {

	private static final long serialVersionUID = 1L;
	
	WaitExpiredException(String message) {
		super(message);
	}
}
