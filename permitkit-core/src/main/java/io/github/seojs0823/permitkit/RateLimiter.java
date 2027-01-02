package io.github.seojs0823.permitkit;

import java.time.Duration;

/**
 * 요청을 허용할지 판정하는 Rate Limiter의 중심 인터페이스.
 *
 * <p>호출자는 보호할 작업을 실행하기 전에 {@code tryAcquire}를 호출하고, 결과가 허용인
 * 경우에만 작업을 진행한다. 사용하는 알고리즘과 상태의 저장 위치는 드러내지 않으므로,
 * 호출하는 코드를 바꾸지 않고 한도의 종류를 변경할 수 있다.
 *
 * <pre>{@code
 * RateLimitResult result = limiter.tryAcquire(userId);
 * if (!result.isAllowed()) {
 *     // result.retryAfter()가 지난 뒤 다시 시도하도록 안내한다.
 * }
 * }</pre>
 *
 * <h2>키</h2>
 *
 * <p>사용량은 키마다 독립적으로 계산한다. 사용자 ID처럼 한도를 따로 적용할 대상을
 * 키로 사용한다. 키 없이 호출한 요청은 모두 하나의 한도를 공유하며, 키를 지정한 요청과
 * 사용량이 섞이지 않는다.
 *
 * <h2>사용량</h2>
 *
 * <p>허용된 요청만 사용량을 1만큼 차감한다. 거부된 요청은 차감하지 않으므로 거부된 뒤
 * 반복해서 시도해도 대기 시간이 늘어나지 않는다. 허용된 사용량을 되돌리는 방법은
 * 제공하지 않는다.
 *
 * <h2>동시성</h2>
 *
 * <p>구현체는 여러 스레드에서 동시에 호출해도 안전해야 하며, 동시 요청에서도 한도를
 * 초과하여 허용하지 않아야 한다.
 *
 * @see RateLimiters
 * @see RateLimitResult
 */
public interface RateLimiter {

	/**
	 * 모든 호출자가 공유하는 하나의 한도로 요청을 판정한다.
	 *
	 * <p>외부 API 전체 호출량처럼 대상을 구분하지 않는 한도에 사용한다. 기다리지 않고
	 * 즉시 반환한다.
	 *
	 * @return 판정 결과
	 */
	RateLimitResult tryAcquire();
	
	/**
	 * 지정한 키의 한도로 요청을 판정한다. 기다리지 않고 즉시 반환한다.
	 *
	 * @param key 한도를 따로 적용할 대상을 식별하는 키
	 * @return 판정 결과
	 * @throws NullPointerException     {@code key}가 {@code null}인 경우
	 * @throws IllegalArgumentException {@code key}가 빈 문자열인 경우
	 */
	RateLimitResult tryAcquire(String key);
	
	/**
	 * 지정한 키의 한도로 요청을 판정하고, 거부되면 최대 {@code maxWait}까지 기다리며 다시
	 * 시도한다.
	 *
	 * <p>남은 대기 시간 안에 허용될 수 없다고 판단하면 기다리지 않고 즉시 거부 결과를
	 * 반환한다. 따라서 거부 결과를 받았더라도 {@code maxWait}만큼 기다렸다고 볼 수 없다.
	 *
	 * <p>기다리는 동안 현재 스레드를 차단한다. 대기 순서는 보장하지 않으므로, 기다린 뒤에도
	 * 다른 요청이 먼저 한도를 사용하면 남은 시간 안에서 다시 기다리거나 거부될 수 있다.
	 *
	 * @param key     한도를 따로 적용할 대상을 식별하는 키
	 * @param maxWait 기다릴 수 있는 최대 시간. 0이면 기다리지 않는다
	 * @return 마지막 시도의 판정 결과
	 * @throws InterruptedException 기다리는 중에 현재 스레드가 인터럽트된 경우. 저장소의
	 *                              대답을 기다리던 중이었다면 사용량이 차감되었을 수 있다
	 * @throws NullPointerException     {@code key} 또는 {@code maxWait}가 {@code null}인 경우
	 * @throws IllegalArgumentException {@code key}가 빈 문자열이거나 {@code maxWait}가 음수인
	 *                                  경우
	 */
	RateLimitResult tryAcquire(String key, Duration maxWait) throws InterruptedException;
	
	/**
	 * 모든 호출자가 공유하는 하나의 한도로 요청을 판정하고, 거부되면 최대 {@code maxWait}까지
	 * 기다리며 다시 시도한다.
	 * 
	 * <p>기다리는 방식은 {@link #tryAcquire(String, Duration)}과 같다.
	 * 
	 * @param maxWait 기다릴 수 있는 최대 시간. 0이면 기다리지 않는다.
	 * @return 마지막 시도의 판정 결과
	 * @throws InterruptedException 기다리는 중에 현재 스레드가 인터럽트된 경우. 저장소의
	 *                              대답을 기다리던 중이었다면 사용량이 차감되었을 수 있다
   * @throws NullPointerException {@code maxWait}가 {@code null}인 경우
   * @throws IllegalArgumentException {@code maxWait}가 음수인 경우
	 */
	RateLimitResult tryAcquire(Duration maxWait) throws InterruptedException;
}
