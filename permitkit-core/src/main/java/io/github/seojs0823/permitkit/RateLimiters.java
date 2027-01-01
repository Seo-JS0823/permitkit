package io.github.seojs0823.permitkit;

import java.time.Duration;
import java.time.InstantSource;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

import io.github.seojs0823.permitkit.internal.DefaultRateLimiter;
import io.github.seojs0823.permitkit.internal.ResultPublisher;
import io.github.seojs0823.permitkit.internal.StoreCallLimiter;

/**
 * 등록한 {@link RateLimitPolicy}마다 {@link RateLimiter}를 생성하고 이름으로 제공하는
 * 레지스트리. 라이브러리를 사용하는 시작점이다.
 *
 * <pre>{@code
 * RateLimiters limiters = RateLimiters.builder()
 *         .policy(RateLimitPolicy.of("post", Limit.fixedWindow(5, Duration.ofMinutes(1))))
 *         .build();
 *
 * RateLimitResult result = limiters.get("post").tryAcquire(userId);
 * }</pre>
 *
 * <h2>상태의 범위</h2>
 *
 * <p>사용량은 기본적으로 메모리에 보관하므로 인스턴스마다 한도를 따로 센다.
 * {@link Builder#store(RateLimitStore)}로 저장소를 지정하면 같은 저장소를 쓰는
 * 인스턴스끼리 한도를 함께 쓴다.
 *
 * <h2>동시성</h2>
 *
 * <p>생성한 뒤에는 정책을 추가하거나 제거할 수 없다. 이 클래스와 {@link #get(String)}이
 * 반환하는 {@code RateLimiter}는 여러 스레드에서 동시에 사용해도 안전하다.
 *
 * @see RateLimitPolicy
 */
public final class RateLimiters {

	private final Map<String, RateLimiter> limiters;
	
	private RateLimiters(Map<String, RateLimiter> limiters) {
		this.limiters = Map.copyOf(limiters);
	}
	
	/**
	 * 등록된 정책이 없고 시스템 시계를 사용하는 빌더를 생성한다.
	 *
	 * @return 새로운 빌더
	 */
	public static Builder builder() {
		return new Builder();
	}
	
	/**
	 * 지정한 이름의 정책을 적용하는 {@code RateLimiter}를 반환한다.
	 *
	 * <p>같은 이름에는 항상 같은 인스턴스를 반환하므로 사용량이 유지된다. 이름을 잘못 쓴
	 * 경우 한도 없이 진행되지 않도록 {@code null}을 반환하는 대신 예외를 던진다.
	 *
	 * @param name 등록한 정책의 이름
	 * @return 정책을 적용하는 {@code RateLimiter}
	 * @throws NullPointerException     {@code name}이 {@code null}인 경우
	 * @throws IllegalArgumentException 해당 이름의 정책이 등록되지 않은 경우
	 */
	public RateLimiter get(String name) {
		Objects.requireNonNull(name, "name");
		RateLimiter limiter = limiters.get(name);
		
		if (limiter == null) {
			throw new IllegalArgumentException("unknown policy name: " + name + ", registered: " + limiters.keySet());
		}
		
		return limiter;
	}
	
	/**
	 * {@link RateLimiters}를 구성하는 빌더.
	 *
	 * <p>여러 스레드에서 동시에 사용하는 것은 안전하지 않다.
	 */
	public static final class Builder {
		
		/** 부하 시험을 거쳐 정하기 전까지 쓰는 임시 기본값 */
		private int maxInFlight = 256;
		
		private final Map<String, RateLimitPolicy> policies = new HashMap<>();
		private final Map<String, OnStoreFailure> overrides = new HashMap<>();
		private final List<RateLimitListener> listeners = new ArrayList<>();
		
		private InstantSource clock = InstantSource.system();
		private RateLimitStore store;
		private OnStoreFailure onStoreFailure = OnStoreFailure.DENY;
		private Duration storeTimeout = Duration.ofMillis(100);
		private String keyPrefix = "permitkit";
		
		private Builder() {}
		
		/**
		 * 정책을 등록한다.
		 *
		 * @param policy 등록할 정책
		 * @return 이 빌더
		 * @throws NullPointerException     {@code policy}가 {@code null}인 경우
		 * @throws IllegalArgumentException 같은 이름의 정책이 이미 등록된 경우
		 */
		public Builder policy(RateLimitPolicy policy) {
			Objects.requireNonNull(policy, "policy");
			
			if (policies.containsKey(policy.name())) {
				throw new IllegalArgumentException("duplicate policy name: " + policy.name());
			}
			
			policies.put(policy.name(), policy);
			
			return this;
		}
		
		/**
		 * 저장소 장애 시의 처리 방법을 따로 지정하여 정책을 등록한다.
		 * 
		 * @param policy 등록할 정책
		 * @param onStoreFailure 이 정책에만 적용할 방법
		 * @return 이 빌더
		 * @throws NullPointerException 인자가 {@code null}인 경우
		 * @throws IllegalArgumentException 같은 이름의 정책을 이미 등록한 경우
		 */
		public Builder policy(RateLimitPolicy policy, OnStoreFailure onStoreFailure) {
			Objects.requireNonNull(onStoreFailure, "onStoreFailure");
			policy(policy);
			overrides.put(policy.name(), onStoreFailure);
			return this;
		}
		
		/**
		 * 현재 시각을 제공할 시계를 지정한다. 지정하지 않으면 시스템 시계를 사용한다.
		 *
		 * <p>주로 테스트에서 시간을 제어할 때 사용한다. 시계는 여러 스레드에서 동시에 호출해도
		 * 안전해야 한다. {@link RateLimiter#tryAcquire(String, java.time.Duration)}는 이 시계와
		 * 무관하게 실제 시간만큼 기다리므로, 멈춰 있는 시계와 함께 사용하면 대기가 끝나지 않을
		 * 수 있다.
		 *
		 * @param clock 현재 시각을 제공할 시계
		 * @return 이 빌더
		 * @throws NullPointerException {@code clock}이 {@code null}인 경우
		 */
		public Builder clock(InstantSource clock) {
			this.clock = Objects.requireNonNull(clock, "clock");
			return this;
		}
		
		/**
		 * 상태를 보관할 저장소를 지정한다.
		 * 
		 * <p>같은 저장소를 쓰는 애플리케이션 인스턴스끼리 한도를 함께 쓴다. 지정하지 않으면
		 * 상태를 메모리에 두므로 인스턴스마다 한도를 따로 센다.
		 * 
		 * @param store 상태를 보관할 저장소
		 * @return 이 빌더
		 * @throws NullPointerException {@code store}가 {@code null}인 경우
		 */
		public Builder store(RateLimitStore store) {
			this.store = Objects.requireNonNull(store, "store");
			return this;
		}
		
		/**
		 * 저장소에 쓰는 모든 키의 맨 앞에 붙일 접두사를 지정한다.
		 * 
		 * <p>여러 애플리케이션이 저장소 하나를 함께 쓸 때 서로의 한도가 섞이지 않게 한다.
		 * 지정하지 않으면 {@code permitkit}이다. 저장소를 지정하지 않았다면 쓰이지 않는다.
		 * 
		 * @param keyPrefix 키의 접두사
		 * @return 이 빌더
		 * @throws NullPointerException {@code keyPrefix}가 {@code null}인 경우
		 * @throws IllegalArgumentException {@code keyPrefix}가 비어 있는 경우
		 */
		public Builder keyPrefix(String keyPrefix) {
			Objects.requireNonNull(keyPrefix, "keyPrefix");
			if (keyPrefix.isBlank()) {
				throw new IllegalArgumentException("keyPrefix must not be blank");
			}
			this.keyPrefix = keyPrefix;
			return this;
		}
		
		/**
		 * 저장소 장애로 판정하지 못했을 때 요청을 처리하는 기본 방법을 지정한다.
		 * 
		 * <p>방법을 따로 지정하지 않은 모든 정책에 적용되며, 정책을 등록한 순서와는 관계없다.
		 * 지정하지 않으면 {@link OnStoreFailure#DENY}다.
		 * 
		 * @param onStoreFailure 요청을 처리하는 방법
		 * @return 이 빌더
		 * @throws NullPointerException {@code onStoreFailure}가 {@code null}인 경우
		 */
		public Builder onStoreFailure(OnStoreFailure onStoreFailure) {
			this.onStoreFailure = Objects.requireNonNull(onStoreFailure, "onStoreFailure");
			return this;
		}
		
		/**
		 * 저장소를 쓰는 판정 하나를 기다릴 최대 시간을 지정한다.
		 * 
		 * <p>시간이 지나면 저장소 장애로 보고 {@link OnStoreFailure} 설정에 따라 처리한다.
		 * 저장소에서는 요청이 뒤늦게 처리될 수 있으므로, 거부된 요청이 한도를 소비하기도 한다.
		 * 
		 * <p>지정하지 않으면 100밀리초다. 저장소를 지정하지 않았다면 쓰이지 않는다.
		 * 
		 * @param storeTimeout 기다릴 최대 시간
		 * @return 이 빌더
		 * @throws NullPointerException {@code storeTimeout}이 {@code null}인 경우
		 * @throws IllegalArgumentException {@code storeTimeout}이 0 이하인 경우
		 */
		public Builder storeTimeout(Duration storeTimeout) {
			Objects.requireNonNull(storeTimeout, "storeTimeout");
			if (!storeTimeout.isPositive()) {
				throw new IllegalArgumentException("storeTimeout must be positive: " + storeTimeout);
			}
			this.storeTimeout = storeTimeout;
			return this;
		}
		
		/**
		 * 저장소를 쓰는 판정을 동시에 몇 개까지 진행할지 지정한다.
		 * 
		 * <p>상한에 이르면 저장소를 부르지 않고 바로 저장소 장애로 보며, {@link OnStoreFailure}
		 * 설정에 따라 처리한다. 저장소가 느려졌을 때 끝나지 않은 호출이 한없이 쌓이지 않게 한다.
		 * 
		 * <p>모든 정책이 상한 하나를 함께 쓴다. 지정하지 않으면 256이다. 저장소를 지정하지
		 * 않았다면 쓰이지 않는다.
		 * 
		 * @param maxInFlight 동시에 진행할 최대 개수
		 * @return 이 빌더
		 * @throws IllegalArgumentException {@code maxInFlight}가 0 이하인 경우
		 */
		public Builder maxInFlight(int maxInFlight) {
			if (maxInFlight <= 0) {
				throw new IllegalArgumentException(
						"maxInFlight must be positive: " + maxInFlight);
			}
			this.maxInFlight = maxInFlight;
			return this;
		}
		
		/**
		 * 판정 결과를 전달받을 리스너를 추가한다.
		 * 
		 * <p>모든 정책의 결과를 전달하며, 여러 개를 추가하면 추가한 순서대로 호출한다.
		 * 
		 * @param listener 결과를 전달받을 리스너
		 * @return 이 빌더
		 * @throws NullPointerException {@code listener}가 {@code null}인 경우
		 */
		public Builder listener(RateLimitListener listener) {
			listeners.add(Objects.requireNonNull(listener, "listener"));
			return this;
		}
		
		/**
		 * 등록된 정책마다 {@code RateLimiter}를 생성하여 {@code RateLimiters}를 구성한다.
		 *
		 * <p>호출할 때마다 사용량을 공유하지 않는 새로운 인스턴스를 반환한다. 이후 빌더를
		 * 변경해도 이미 생성한 인스턴스에는 영향을 주지 않는다.
		 *
		 * @return 새로운 {@code RateLimiters}
		 */
		public RateLimiters build() {
			StoreCallLimiter callLimiter = new StoreCallLimiter(storeTimeout, maxInFlight);
			
			Map<String, RateLimiter> limiters = new HashMap<>();
			for (RateLimitPolicy policy : policies.values()) {
				ResultPublisher publisher = new ResultPublisher(policy.name(), listeners);
				limiters.put(policy.name(), createLimiter(policy, callLimiter).publishingTo(publisher));
			}
			return new RateLimiters(limiters);
		}
		
		private DefaultRateLimiter createLimiter(RateLimitPolicy policy, StoreCallLimiter callLimiter) {
			if (store != null) {
				OnStoreFailure resolved = overrides.getOrDefault(policy.name(), onStoreFailure);
				return DefaultRateLimiter.withStore(keyPrefix, policy, store, resolved, callLimiter, clock);
			}
			return DefaultRateLimiter.withLimits(policy.limits(), clock);
		}
	}
}
