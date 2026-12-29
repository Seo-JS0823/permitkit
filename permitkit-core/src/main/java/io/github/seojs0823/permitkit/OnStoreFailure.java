package io.github.seojs0823.permitkit;

/**
 * 저장소 장애로 한도를 판정하지 못했을 대 요청을 처리하는 방법.
 * 
 * <p>어느 쪽을 고르더라도 결과의 {@link RateLimitResult#outcome()}은
 * {@link RateLimitResult.Outcome#STORE_FAILURE}이므로, 정상적으로 판정한 결과와 구분할 수 있다.
 * 
 * @see RateLimiters.Builder#onStoreFailure(OnStoreFailure)
 */
public enum OnStoreFailure {

	/**
	 * 요청을 허용한다. 장애가 이어지는 동안에는 한도가 적용되지 않는다.
	 * 
	 * <p>조회처럼 한도보다 서비스를 계속 제공하는 것이 중요한 기능에 적합하다.
	 */
	ALLOW,
	
	/**
	 * 요청을 거부한다. 장애가 이어지는 동안에는 이 한도를 쓰는 기능을 사용할 수 없다.
	 * 
	 * <p>로그인 시도처럼 한도 없이 허용하면 위험한 기능에 적합하다.
	 */
	DENY
}
