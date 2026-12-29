package io.github.seojs0823.permitkit;

import java.time.Duration;

/**
 * 요청을 판정한 결과를 전달받는다.
 * 
 * <p>지표를 세거나 로그를 남기는 데 쓴다. {@link RateLimiters.Builder#listener}로 등록하면
 * {@code tryAcquire} 호출이 결과를 반환하기 직전에 한 번 호출된다. 전달받은 결과를 바꿀 수는
 * 없으며, 여기서 예외를 던져도 판정은 그대로 유지된다.
 * 
 * <p>요청을 처리하는 스레드에서 바로 호출하므로 오래 걸리는 작업은 다른 스레드에 맡겨야
 * 한다. 여러 스레드에서 동시에 호출해도 안전하도록 구현해야 한다.
 * 
 * <p>사용자 식별 정보가 로그나 지표에 남지 않도록 요청의 키는 전달하지 않는다.
 */
@FunctionalInterface
public interface RateLimitListener {

	/**
	 * 판정이 끝났을 때 호출된다. 기다리는 도중 인터럽트되면 호출되지 않는다.
	 * 
	 * @param policyName 적용한 정책의 이름
	 * @param result 호출한 쪽에 반환할 결과
	 * @param waited 한도가 풀리기를 기다린 시간. 기다리지 않았으면 0
	 */
	void onResult(String policyName, RateLimitResult result, Duration waited);
}
