package io.github.seojs0823.permitkit.internal;

import java.time.Duration;
import java.time.Instant;
import java.time.InstantSource;
import java.util.Arrays;
import java.util.HashMap;
import java.util.Map;
import java.util.Objects;

import io.github.seojs0823.permitkit.RateLimitStore;

/**
 * 힙 메모리의 맵에 상태를 보관하는 테스트용 {@link RateLimitStore} 구현체.
 *
 * <p>외부 저장소 없이 저장소 계약을 검증하기 위해 사용한다. 모든 연산을 하나의
 * 모니터로 직렬화하여 원자성을 보장하므로, 서로 다른 키의 요청도 동시에 처리되지
 * 않는다. 처리량보다 단순함을 우선한 구현이며 운영 환경에는 적합하지 않다.
 *
 * <p>만료된 상태는 조회할 때 제외할 뿐 맵에서 제거하지 않는다.
 */
public class MapRateLimitStore implements RateLimitStore {

	/**
	 * 저장된 값 하나
	 * 
	 * @param state 저장된 바이트
	 * @param expiresAt 값이 만료되는 시각
	 */
	private record Entry(byte[] state, Instant expiresAt) {}
	
	private final InstantSource clock;
	private final Map<String, Entry> entries = new HashMap<>();
	
	/**
	 * 빈 저장소를 만든다.
	 * 
	 * @param clock 만료를 판단할 때 쓰는 시계
	 */
	MapRateLimitStore(InstantSource clock) {
		this.clock = Objects.requireNonNull(clock, "clock");
	}
	
	/**
	 * {@inheritDoc}
	 * 
	 * <p>복사본을 돌려주므로, 받은 쪽이 고쳐도 저장된 값은 그대로다.
	 */
	@Override
	public synchronized Snapshot read(String key) {
		Objects.requireNonNull(key, "key");
		Instant now = clock.instant();
		byte[] state = findState(key, now);
		
		return  new Snapshot(state == null ? null : state.clone(), now);
	}
	
	@Override
	public synchronized boolean compareAndSet(
			String key, byte[] expected, byte[] next, Duration timeToLive
	) {
		Objects.requireNonNull(key, "key");
		Objects.requireNonNull(next, "next");
		Objects.requireNonNull(timeToLive, "timeToLive");
		if (!timeToLive.isPositive()) {
			throw new IllegalArgumentException("timeToLive must be positive: " + timeToLive);
		}
		
		Instant now = clock.instant();
		byte[] current = findState(key, now);
		
		if (!Arrays.equals(current, expected)) {
			return false;
		}
		
		entries.put(key, new Entry(next.clone(), now.plus(timeToLive)));
		return true;
	}
	
	/**
	 * 저장된 상태를 찾는다.
	 * 
	 * @param key 상태를 구분하는 키
	 * @param now 현재 시각
	 * @return 저장된 상태. 없거나 만료되었으면 {@code null}
	 */
	private byte[] findState(String key, Instant now) {
		Entry entry = entries.get(key);
		if (entry == null) {
			return null;
		}
		
		if (!entry.expiresAt().isAfter(now)) {
			return null;
		}
		
		return entry.state();
	}
}
