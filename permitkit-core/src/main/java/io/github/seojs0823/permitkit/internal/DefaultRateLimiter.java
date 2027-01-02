package io.github.seojs0823.permitkit.internal;

import java.time.Duration;
import java.time.Instant;
import java.time.InstantSource;
import java.util.List;
import java.util.Objects;

import io.github.seojs0823.permitkit.Limit;
import io.github.seojs0823.permitkit.OnStoreFailure;
import io.github.seojs0823.permitkit.RateLimitPolicy;
import io.github.seojs0823.permitkit.RateLimitResult;
import io.github.seojs0823.permitkit.RateLimitResult.Outcome;
import io.github.seojs0823.permitkit.internal.algorithm.Algorithm;
import io.github.seojs0823.permitkit.internal.algorithm.AlgorithmFactory;
import io.github.seojs0823.permitkit.internal.algorithm.Judgment;
import io.github.seojs0823.permitkit.internal.codec.StateCodecFactory;
import io.github.seojs0823.permitkit.RateLimitStore;
import io.github.seojs0823.permitkit.RateLimiter;

/**
 * 힙 메모리에 상태를 두는 {@link RateLimiter}의 기본 구현체.
 *
 * <p>판정은 {@link DecisionExecutor}에 위임한다. 상태를 메모리에 두면
 * {@link MemoryExecutor}, 저장소에 두면 {@link StoreExecutor}가 실행한다.
 */
public final class DefaultRateLimiter implements RateLimiter {

	/**
	 * 키 없는 요청이 공유하는 키. 사용자는 빈 문자열을 키로 쓸 수 없으므로 겹치지 않는다.
	 */
	private static final String SHARED_KEY = "";
	
	/**
	 * 요청 하나를 저장소에서 판정할 때 시도할 최대 횟수.
	 */
	private static final int MAX_ATTEMPTS = 10;
	
	/**
	 * 저장소를 쓰는 판정에 제한 시간을 따로 두지 않을 때 쓰는 값.
	 */
	private static final Duration NO_LIMIT = Duration.ofSeconds(Long.MAX_VALUE);
	
	/**
	 * 기다린 뒤의 판정이 최대 대기 시간을 넘겨도 되는 시간
	 * 
	 * <p>끝나기 직전에 깨어난 요청도 저장소에 다녀올 수 있게 한다.
	 */
	private static final Duration LAST_CALL_GRACE = Duration.ofMillis(30);
	
	private final DecisionExecutor executor;
	private final InstantSource clock;
	private final Sleeper sleeper;
	private final ResultPublisher publisher;
	
	private final OnStoreFailure onStoreFailure;
	
	public DefaultRateLimiter(Limit limit, InstantSource clock) {
		this(limit, clock, Thread::sleep);
	}
	
	/**
	 * 실제로 기다리지 않는 테스트를 위해 대기 방법을 교체할 수 있는 생성자.
	 */
	DefaultRateLimiter(Limit limit, InstantSource clock, Sleeper sleeper) {
		this(AlgorithmFactory.create(limit), clock, sleeper);
	}
	
	private DefaultRateLimiter(Algorithm<?> algorithm, InstantSource clock, Sleeper sleeper) {
		this(
				inMemory(new MemoryExecutor<>(algorithm, clock)),
				OnStoreFailure.DENY, clock, sleeper,
				new ResultPublisher("", List.of())
		);
	}
	
	private DefaultRateLimiter(DecisionExecutor executor, OnStoreFailure onStoreFailure, InstantSource clock, Sleeper sleeper) {
		this(executor, onStoreFailure, clock, sleeper, new ResultPublisher("", List.of()));
	}
	
	private DefaultRateLimiter(DecisionExecutor executor, OnStoreFailure onStoreFailure,
			InstantSource clock, Sleeper sleeper, ResultPublisher publisher) {
		this.executor = Objects.requireNonNull(executor, "executor");
		this.onStoreFailure = Objects.requireNonNull(onStoreFailure, "onStoreFailure");
		this.clock = Objects.requireNonNull(clock, "clock");
		this.sleeper = Objects.requireNonNull(sleeper, "sleeper");
		this.publisher = Objects.requireNonNull(publisher, "publisher");
	}
	
	/**
	 * 판정 결과를 전달하는 새 인스턴스를 만든다.
	 * 사용량은 이 인스턴스와 함께 쓴다.
	 */
	public DefaultRateLimiter publishingTo(ResultPublisher publisher) {
		return new DefaultRateLimiter(executor, onStoreFailure, clock, sleeper, publisher);
	}
	
	/**
	 * 상태를 저장소에 두어 여러 인스턴스가 한도를 함께 쓰는 {@code RateLimiter}를 만든다.
	 * 
	 * @param keyPrefix 저장 키의 맨 앞에 붙일 접두사
	 * @param policy 적용할 정책. 이름과 한도가 같은 인스턴스끼리 한도를 함께 쓴다.
	 * @param store 상태를 보관할 저장소
	 * @param onStoreFailure 저장소 장애로 판정하지 못했을 때 처리하는 방법
	 * @param callLimiter 저장소를 쓰는 판정을 제한할 객체. 저장소가 같으면 함께 쓴다.
	 * @param clock 저장소가 시각을 제공하지 않을 때와 대기 시간을 잴 때 쓸 시계
	 * @return 저장소를 사용하는 {@code RateLimiter}
	 */
	public static DefaultRateLimiter withStore(String keyPrefix,
			RateLimitPolicy policy, RateLimitStore store, OnStoreFailure onStoreFailure,
			StoreCallLimiter callLimiter, InstantSource clock) {
		StoreKeys keys = new StoreKeys(keyPrefix, policy);
		DecisionExecutor executor = store instanceof DecidingStore decidingStore
				? decideInStore(decidingStore, policy.limits())
				: decideInJava(store, policy.limits(), clock);
		
		DecisionExecutor withStoreKey =
				(key, maxTime) -> callLimiter.call(() -> executor.execute(keys.of(key), maxTime), maxTime);
		
		return new DefaultRateLimiter(withStoreKey, onStoreFailure, clock, Thread::sleep);
	}
	
	/**
	 * 모든 한도를 함께 적용하는 인스턴스를 생성한다.
	 *
	 * @param limits 하나 이상의 한도
	 * @param clock  현재 시각을 제공할 시계
	 * @return 새로운 인스턴스
	 */
	public static DefaultRateLimiter withLimits(List<Limit> limits, InstantSource clock) {
		return new DefaultRateLimiter(AlgorithmFactory.createAll(limits), clock, Thread::sleep);
	}
	
	@Override
	public RateLimitResult tryAcquire() {
		return publish(acquire(SHARED_KEY), Duration.ZERO);
	}

	@Override
	public RateLimitResult tryAcquire(String key) {
		checkKey(key);
		return publish(acquire(key), Duration.ZERO);
	}

	@Override
	public RateLimitResult tryAcquire(String key, Duration maxWait) throws InterruptedException {
		checkKey(key);
		return acquireWithin(key, maxWait);
	}
	
	@Override
	public RateLimitResult tryAcquire(Duration maxWait) throws InterruptedException {
		return acquireWithin(SHARED_KEY, maxWait);
	}
	
	private RateLimitResult acquireWithin(String key, Duration maxWait) throws InterruptedException {
		Objects.requireNonNull(maxWait, "maxWait");
		if (maxWait.isNegative()) {
			throw new IllegalArgumentException("maxWait must not be negative: " + maxWait);
		}
		
		Instant startedAt = clock.instant();
		Duration waited = Duration.ZERO;
		RateLimitResult result = acquire(key);
		while(true) {
			if (result.outcome() == Outcome.STORE_FAILURE && Thread.interrupted()) {
				throw new InterruptedException("interrupted while waiting for store");
			}
			
			// 다른 요청에 밀려 여러 번 기다려도 전체 대기가 maxWait를 넘지 않게 한다.
			Duration remaining = remaining(maxWait, startedAt);
			if (result.outcome() != Outcome.REJECTED || result.retryAfter().compareTo(remaining) > 0) {
				return publish(result, waited);
			}
			
			sleeper.sleep(result.retryAfter());
			waited = waited.plus(result.retryAfter());
			
			try {
				result = acquire(key, remaining(maxWait, startedAt).plus(LAST_CALL_GRACE));
			} catch (WaitExpiredException e) {
				// 저장소의 장애가 아니라 시간이 다 된 것이므로, 마지막 거부를 그대로 알린다.
				return publish(result, waited);
			}
		}
	}
	
	private Duration remaining(Duration maxWait, Instant startedAt) {
		return maxWait.minus(Duration.between(startedAt, clock.instant()));
	}
	
	private static void checkKey(String key) {
		Objects.requireNonNull(key, "key");
		if (key.isEmpty()) {
			throw new IllegalArgumentException("key must not be empty");
		}
	}
	
	private RateLimitResult publish(RateLimitResult result, Duration waited) {
		publisher.publish(result, waited);
		return result;
	}
	
	private RateLimitResult acquire(String key) {
		return acquire(key, NO_LIMIT);
	}
	
	private RateLimitResult acquire(String key, Duration maxTime) {
		Judgment decision;
		
		try {
			decision = executor.execute(key, maxTime);
		} catch (StoreFailureException e) {
			return RateLimitResult.storeFailure(onStoreFailure, e);
		}
		
		if (decision.allowed()) {
			return RateLimitResult.allowed();
		}
		return RateLimitResult.rejected(decision.retryAfter());
	}
	
	/** 저장소에 판정을 통째로 맡긴다. */
	private static DecisionExecutor decideInStore(DecidingStore store, List<Limit> limits) {
		return (key, maxTime) -> {
			try {
				return store.decide(key, limits);
			} catch (RuntimeException e) {
				throw new StoreFailureException("failed to decide in store", e);
			}
		};
	}
	
	/** 저장소에서는 읽고 저장하기만 하고, 판정은 자바에서 계산한다. */
	private static DecisionExecutor decideInJava(RateLimitStore store, List<Limit> limits, InstantSource clock) {
		StoreExecutor<?> executor = new StoreExecutor<>(
				AlgorithmFactory.createAll(limits),
				StateCodecFactory.createAll(limits),
				store,
				clock,
				MAX_ATTEMPTS
		);
		return (key, maxTime) -> executor.execute(key);
	}
	
	private static DecisionExecutor inMemory(MemoryExecutor<?> executor) {
		return (key, maxTime) -> executor.execute(key);
	}
}
