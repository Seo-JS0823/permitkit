package io.github.seojs0823.permitkit.internal;

import java.time.Duration;
import java.time.Instant;
import java.time.InstantSource;
import java.util.Objects;

import io.github.seojs0823.permitkit.RateLimitStore;
import io.github.seojs0823.permitkit.internal.algorithm.Algorithm;
import io.github.seojs0823.permitkit.internal.algorithm.Decision;
import io.github.seojs0823.permitkit.internal.codec.StateCodec;

/**
 * 상태를 {@link RateLimitStore}에 두고 판정을 실행한다.
 * 
 * <p>읽기, 판정, 저장을 하나의 시도로 묶는다. 그사이 다른 인스턴스가 상태를 바꿔 저장에
 * 실패하면 이미 내린 판정은 버리고 읽기부터 다시 시도한다. 시도할 때마다 네트워크를
 * 오갈 수 있으므로 {@link MemoryExecutor}와 달리 횟수에 상한을 둔다.
 * 
 * <p>판정에는 저장소의 시각을 우선 사용하여, 인스턴스마다 시계가 달라도 같은 기준으로
 * 판정한다.
 * 
 * <p>여러 스레드가 공유할 수 있다.
 * 
 * @param <S> 알고리즘이 쓰는 상태의 타입
 */
final class StoreExecutor<S> {

	private final Algorithm<S> algorithm;
	private final StateCodec<S> codec;
	private final RateLimitStore store;
	private final InstantSource clock;
	private final int maxAttempts;
	
	/**
	 * @param algorithm 판정에 쓸 알고리즘
	 * @param codec {@code algorithm}의 상태를 변환하는 코덱
	 * @param store 상태를 보관할 저장소
	 * @param clock 저장소가 시각을 제공하지 않을 때 대신 쓸 시계
	 * @param maxAttempts 요청 하나를 판정할 때 시도할 최대 횟수
	 * @throws IllegalArgumentException {@code maxAttempts}가 0이하인 경우
	 */
	StoreExecutor(Algorithm<S> algorithm, StateCodec<S> codec,RateLimitStore store,
			InstantSource clock, int maxAttempts) {
		this.algorithm = Objects.requireNonNull(algorithm, "algorithm");
		this.codec = Objects.requireNonNull(codec, "codec");
		this.store = Objects.requireNonNull(store, "store");
		this.clock = Objects.requireNonNull(clock, "clock");
		if (maxAttempts <= 0) {
			throw new IllegalArgumentException("maxAttempts must be positive: " + maxAttempts);
		}
		this.maxAttempts = maxAttempts;
	}
	
	/**
	 * 요청 하나를 판정하고, 허용하면 바뀐 상태를 저장한다.
	 * 
	 * @param key 상태를 식별하는 키
	 * @return 판정 결과
	 * @throws NullPointerException {@code key}가 {@code null}인 경우
	 * @throws StoreFailureException 저장소가 예외를 던지거나, 저장된 상태를 해석할 수 없거나,
	 *                               최대 횟수까지 시도해도 저장하지 못한 경우
	 */
	Decision<S> execute(String key) {
		Objects.requireNonNull(key, "key");
		
		for (int attempt = 0; attempt < maxAttempts; attempt++) {
			RateLimitStore.Snapshot snapshot = read(key);
			Instant now = snapshot.storeTime() != null ? snapshot.storeTime() : clock.instant();
			S current = snapshot.state() != null
					? decode(snapshot.state())
					: algorithm.initialState(now);
			
			Decision<S> decision = algorithm.decide(current, now);
			
			if (!decision.allowed()) {
				return decision;
			}
			
			if (save(key, snapshot.state(), decision.nextState(), now)) {
				return decision;
			}
		}
		
		throw new StoreFailureException("state changed by others during all " + maxAttempts + " attempts");
	}
	
	private RateLimitStore.Snapshot read(String key) {
		try {
			return store.read(key);
		} catch (RuntimeException e) {
			throw new StoreFailureException("failed to read state", e);
		}
	}
	
	private S decode(byte[] state) {
		try {
			return codec.decode(state);
		} catch (IllegalArgumentException e) {
			throw new StoreFailureException("failed to decode stored state", e);
		}
	}
	
	/**
	 * 읽은 뒤로 상태가 바뀌지 않았을 때만 저장한다.
	 * 
	 * @param stored 읽었던 바이트. 저장된 상태가 없었으면 {@code null}
	 * @return 저장에 성공하면 {@code true}, 그사이 상태가 바뀌었으면 {@code false}
	 */
	private boolean save(String key, byte[] stored, S next, Instant now) {
		byte[] bytes = codec.encode(next);
		Duration timeToLive = Duration.between(now, algorithm.expiresAt(next));
		try {
			return store.compareAndSet(key, stored, bytes, timeToLive);
		} catch (RuntimeException e) {
			throw new StoreFailureException("failed to save state", e);
		}
	}
}
