package io.github.seojs0823.permitkit;

import java.time.Duration;
import java.time.Instant;

/**
 * 키별 Rate Limit 상태를 보관하고 원자적으로 교체하는 저장소의 전략 인터페이스.
 * 
 * <p>여러 애플리케이션 인스턴스가 하나의 한도를 공유하려면 상태를 프로세스 외부에 두어야 한다.
 * 이 인터페이스를 구현하면 Redis나 데이터베이스 같은 외부 저장소를 상태 저장소로 사용할 수 있다.
 * 
 * <p>상태는 직렬화된 바이트 배열로 전달된다. 구현체는 내용을 해석하지 않고 보관과 비교만
 * 수행하므로, 특정 알고리즘이나 상태의 형식에 의존하지 않는다.
 * 
 * <h2>동시성</h2>
 * 
 * <p>상태 갱신은 낙관적 동시성 제어를 따른다. 호출자는 {@link #read(String)}로 읽은
 * 상태에서 다음 상태를 계산하고, {@link #compareAndSet}으로 저장을 시도한다. 그사이
 * 다른 호출자가 상태를 변경했다면 저장은 실패하며, 호출자는 읽기부터 다시 수행해야
 * 한다. 구현체는 여러 스레드에서 동시에 호출해도 안전해야 한다.
 * 
 * <h2>만료</h2>
 * 
 * <p>유효 시간이 지난 상태는 존재하지 않는 것으로 취급한다. 만료된 상태를 실제로
 * 삭제하는 시점은 구현체가 결정한다.
 * 
 * <h2>오류 처리</h2>
 * 
 * <p>연결 실패처럼 연산을 완료할 수 없는 경우 구현체는 비검사 예외를 던져야 한다.
 * 상태가 없는 것처럼 {@code null}을 반환하면 한도를 초과한 요청이 허용될 수 있다.
 * 
 * @see RateLimiter
 */
public interface RateLimitStore {

	/**
	 * 지정한 키의 현재 상태를 조회한다.
	 * 
	 * <p>항상 최신 상태를 반환해야 한다. 복제본 등에서 오래된 상태를 읽으면 이어지는
	 * {@link #compareAndSet}이 실패하여 재시도가 늘어난다.
	 * 
	 * @param key 상태를 식별하는 키
	 * @return 조회 시점의 스냅샷. 상태가 없거나 만료되었더라도 {@code null}이 아니며,
	 * 				 이 경우 {@link Snapshot#state()}가 {@code null}이다.
	 * @throws NullPointerException {@code key}가 {@code null}인 경우
	 */
	Snapshot read(String key);
	
	/**
	 * 현재 상태가 {@code expected}와 일치하는 경우에만 {@code next}로 교체한다.
	 * 
	 * <p>일치 여부는 배열의 참조가 아니라 내용으로 판단한다. 비교와 저장은 하나의
	 * 원자적 연산으로 수행되어야 하며, 저장에 성공하면 유효 시간은
	 * {@code timeToLive}로 새로 설정된다.
	 * 
	 * @param key 상태를 식별하는 키
	 * @param expected 현재 저장되어 있을 것으로 기대하는 상태. {@code null}이면
	 *        상태가 없거나 만료된 경우에만 저장한다
	 * @param next 새로 저장할 상태
	 * @param timeToLive 저장 시점부터 적용되는 유효 시간
	 * @return 교체에 성공하면 {@code true}, 현재 상태가 {@code expected}와 달라
	 *         저장하지 않았으면 {@code false}
	 * @throws NullPointerException {@code key}, {@code next}, {@code timeToLive} 중
	 *                              하나라도 {@code null}인 경우
	 * @throws IllegalArgumentException {@code timeToLive}가 0이하인 경우
	 */
	boolean compareAndSet(String key, byte[] expected, byte[] next, Duration timeToLive);
	
	/**
	 * 특정 시점에 조회한 상태와 그 시점의 저장소 시각.
	 * 
	 * <p>저장소의 시각을 함께 제공하면 인스턴스마다 시스템 시계가 다르더라도 동일한
	 * 기준으로 한도를 판정할 수 있다.
	 * 
	 * <p>배열 컴포넌트를 가지므로 {@code equals}는 {@code state}의 내용이 아닌 참조를
	 * 비교한다. 내용을 비교하려면 배열을 직접 비교해야 한다.
	 * 
	 * @param state 직렬화된 상태. 상태가 없거나 만료되었으면 {@code null}
	 * @param storeTime 조회 시점의 저장소 시각. 저장소가 시각을 제공하지 않으면
	 *                  {@code null}
	 */
	record Snapshot(byte[] state, Instant storeTime) {}
}
