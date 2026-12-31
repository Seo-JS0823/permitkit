package io.github.seojs0823.permitkit.internal;

import java.time.Duration;
import java.time.Instant;
import java.time.InstantSource;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;
import java.util.concurrent.atomic.AtomicReference;

import io.github.seojs0823.permitkit.internal.algorithm.Algorithm;
import io.github.seojs0823.permitkit.internal.algorithm.Decision;

/**
 * 키별 상태를 힙 메모리에 보관하며 {@link Algorithm}의 판정을 실행한다.
 *
 * <p>락 대신 낙관적 동시성 제어를 사용한다. 읽은 상태로 판정을 계산하고, 그사이 상태가
 * 바뀌지 않은 경우에만 저장하며, 바뀌었다면 처음부터 다시 계산한다. 서로 다른 키의 갱신은
 * 이 비교에 영향을 주지 않는다.
 *
 * <p>만료된 상태는 별도의 스레드 없이 요청을 처리하는 중에 주기적으로 삭제한다. 따라서
 * 요청이 없으면 만료된 상태도 메모리에 남는다.
 *
 * @param <S> 알고리즘이 사용하는 상태의 타입. {@code equals}로 변경 여부를 판단한다
 */
public final class MemoryExecutor<S> {

	/**
	 * 정리 작업의 최소 간격. 모든 키를 순회하는 비용이 요청마다 발생하지 않게 한다.
	 */
	private static final Duration CLEANUP_INTERVAL = Duration.ofMinutes(1);
	
	private final Algorithm<S> algorithm;
	private final InstantSource clock;
	private final ConcurrentMap<String, S> states = new ConcurrentHashMap<>();
	
	/**
	 * 다음 정리가 가능한 시각. 이 값을 먼저 교체한 스레드 하나만 정리를 수행한다.
	 */
	private final AtomicReference<Instant> nextCleanupAt;
	
	public MemoryExecutor(Algorithm<S> algorithm, InstantSource clock) {
		this.algorithm = Objects.requireNonNull(algorithm, "algorithm");
		this.clock = Objects.requireNonNull(clock, "clock");
		this.nextCleanupAt = new AtomicReference<>(clock.instant().plus(CLEANUP_INTERVAL));
	}
	
	/**
	 * 지정한 키의 요청을 판정하고, 허용하면 다음 상태를 저장한다.
	 *
	 * @param key 상태를 식별하는 키
	 * @return 판정 결과
	 */
	public Decision<S> execute(String key) {
		Objects.requireNonNull(key, "key");
		cleanUpIfDue();
		
		// 저장에 실패하면 그사이 상태가 바뀐 것이므로 읽기부터 다시 한다.
		while(true) {
			Instant now = clock.instant();

			S stored = states.get(key);
			S current = stored != null ? stored : algorithm.initialState(now);
			
			Decision<S> decision = algorithm.decide(current, now);
			// 거부는 사용량을 바꾸지 않으므로 저장하지 않는다.
			if (!decision.allowed()) {
				return decision;
			}
			
			if (save(key, stored, decision.nextState())) {
				return decision;
			}
		}
	}
	
	/**
	 * 읽은 뒤로 상태가 바뀌지 않은 경우에만 저장한다.
	 *
	 * @param key    상태를 식별하는 키
	 * @param stored 앞서 읽은 상태. 상태가 없었으면 {@code null}
	 * @param next   새로 저장할 상태
	 * @return 저장했으면 {@code true}, 다른 스레드가 먼저 변경했으면 {@code false}
	 */
	private boolean save(String key, S stored, S next) {
		if (stored == null) {
			return states.putIfAbsent(key, next) == null;
		}
		
		return states.replace(key, stored, next);
	}
	
	private void cleanUpIfDue() {
		Instant now = clock.instant();
		Instant dueAt = nextCleanupAt.get();
		if (now.isBefore(dueAt)) {
			return;
		}
		
		if (nextCleanupAt.compareAndSet(dueAt, now.plus(CLEANUP_INTERVAL))) {
			removeExpired();
		}
	}
	
	/**
	 * 만료된 상태를 삭제한다.
	 */
	void removeExpired() {
		Instant now = clock.instant();
		for (Map.Entry<String, S> entry : states.entrySet()) {
			String key = entry.getKey();
			S state = entry.getValue();
			
			boolean expired = !now.isBefore(algorithm.expiresAt(state));
			if (expired) {
				// 확인한 뒤에 새로 저장된 상태를 지우지 않도록 값까지 비교한다.
				states.remove(key, state);
			}
		}
	}
	
	int size() {
		return states.size();
	}
}
