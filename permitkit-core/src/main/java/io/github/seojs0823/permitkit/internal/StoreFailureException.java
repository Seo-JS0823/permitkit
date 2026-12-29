package io.github.seojs0823.permitkit.internal;

/**
 * 저장소의 문제로 요청을 판정하지 못했음을 알리는 예외.
 * 
 * <p>한도를 초과해 거부된 것과는 다르다. 이때 요청을 통과시킬지 막을지는 이 예외를
 * 받는 쪽이 정한다.
 */
final class StoreFailureException extends RuntimeException {

	private static final long serialVersionUID = 1L;
	
	StoreFailureException(String message) {
		super(message);
	}
	
	StoreFailureException(String message, Throwable cause) {
		super(message, cause);
	}
}
