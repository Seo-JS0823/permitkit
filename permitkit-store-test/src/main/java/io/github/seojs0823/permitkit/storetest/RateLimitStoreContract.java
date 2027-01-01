package io.github.seojs0823.permitkit.storetest;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Duration;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.Stream;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

import io.github.seojs0823.permitkit.Limit;
import io.github.seojs0823.permitkit.RateLimitPolicy;
import io.github.seojs0823.permitkit.RateLimitResult;
import io.github.seojs0823.permitkit.RateLimitStore;
import io.github.seojs0823.permitkit.RateLimiter;
import io.github.seojs0823.permitkit.RateLimiters;

/**
 * {@link RateLimitStore} 구현체가 저장소 계약을 준수하는지 검증하는 추상 테스트.
 * 
 * <p>조건부 저장, 키의 분리, 만료, 배열의 방어적 복사, 동시 저장 시의 원자성을 검증한다.
 * 또한 네 알고리즘의 한도를 실제로 걸어, 이 저장소로 한도가 지켜지는지 검증한다.
 * 저장소를 직접 구현했다면 이 클래스를 상속하고 {@link #store()}와
 * {@link #pass(Duration)}를 구현하여 같은 검증을 실행할 수 있다.
 * 
 * <p>테스트마다 새로운 키를 사용하므로, 이전 실행의 데이터가 남아 있는 외부 저장소도
 * 비우지 않고 검증할 수 있다.
 */
public abstract class RateLimitStoreContract {

	private static final Duration TTL = Duration.ofSeconds(10);
	private static final Duration SHORT_TTL = Duration.ofMillis(200);
	private static final byte[] A = {1, 2, 3};
	private static final byte[] B = {4, 5, 6};
	
	private final String key = "test:" + UUID.randomUUID();
	
	/**
	 * 검증할 저장소를 반환한다.
	 * 
	 * @return 검증할 저장소. 한 테스트 안에서는 항상 같은 객체여야 한다.
	 */
	protected abstract RateLimitStore store();
	
	/**
	 * 저장소의 시간이 지정한 만큼 흐르게 한다.
	 * 
	 * <p>시계를 제어할 수 있는 저장소는 시계를 앞으로 돌리고, 그렇지 않으면 실제로
	 * 기다린다. 이 메서드가 끝나면 적어도 {@code duration}이 지나 있어야 한다.
	 * 
	 * @param duration 흐르게 할 시간
	 * @throws InterruptedException 기다리는 동안 인터럽트된 경우
	 */
	protected abstract void pass(Duration duration) throws InterruptedException;
	
	static Stream<Arguments> limitsAndAllowed() {
		Duration hour = Duration.ofHours(1);
		return Stream.of(
				Arguments.of(List.of(Limit.fixedWindow(50, hour)), 50),
				Arguments.of(List.of(Limit.tokenBucket(50, hour, 20)), 20),
				Arguments.of(List.of(Limit.slidingWindowLog(50, hour)), 50),
				// 리키 버킷은 간격을 지키므로 한꺼번에는 하나만 허용한다.
				Arguments.of(List.of(Limit.leakyBucket(50, hour)), 1),
				// 함께 걸면 가장 작은 한도까지만 허용한다.
				Arguments.of(List.of(
						Limit.fixedWindow(50, hour),
						Limit.slidingWindowLog(30, hour)), 30));
	}
	
	@Test
	@DisplayName("저장한 적 없는 키는 state가 null이다")
	void readsNullWhenAbsent() {
		assertNull(store().read(key).state());
	}
	
	@Test
	@DisplayName("expected가 null이면 값이 없을 때만 저장한다")
	void savesOnlyWhenAbsent() {
		assertTrue(store().compareAndSet(key, null, A, TTL));
		assertFalse(store().compareAndSet(key, null, B, TTL));
		assertArrayEquals(A, store().read(key).state());
	}
	
	@Test
	@DisplayName("읽은 값 그대로면 바꾼다")
	void replacesWhenSame() {
		store().compareAndSet(key, null, A, TTL);
		byte[] read = store().read(key).state();
		
		assertTrue(store().compareAndSet(key, read, B, TTL));
		assertArrayEquals(B, store().read(key).state());
	}
	
	@Test
	@DisplayName("그사이 값이 바뀌었으면 바꾸지 않는다")
	void keepsWhenChanged() {
		store().compareAndSet(key, null, B, TTL);
		
		assertFalse(store().compareAndSet(key, A, A, TTL));
		assertArrayEquals(B, store().read(key).state());
	}
	
	@Test
	@DisplayName("키가 다르면 서로 영향을 주지 않는다")
	void separatesKeys() {
		String otherKey = key + ":other";
		
		store().compareAndSet(key, null, A, TTL);
		
		assertNull(store().read(otherKey).state());
		
		assertTrue(store().compareAndSet(otherKey, null, B, TTL));
		
		assertArrayEquals(A, store().read(key).state());
	}
	
	@Test
	@DisplayName("만료된 값은 없는 것으로 본다")
	void treatsExpiredAsAbsent() throws InterruptedException {
		store().compareAndSet(key, null, A, SHORT_TTL);
		pass(SHORT_TTL);
		
		assertNull(store().read(key).state());
    assertFalse(store().compareAndSet(key, A, B, TTL));
    assertTrue(store().compareAndSet(key, null, B, TTL));
	}
	
	@Test
  @DisplayName("밖에서 배열을 고쳐도 저장된 값은 그대로다")
	void copiesArrays() {
		byte[] original = {1, 2, 3};
		store().compareAndSet(key, null, original, TTL);
		
		original[0] = 99;
		store().read(key).state()[0] = 99;
		
		assertArrayEquals(A, store().read(key).state());
	}
	
	@Test
	@DisplayName("동시에 처음 저장하면 하나만 성공한다")
	void onlyOneWinsUnderConcurrency() throws InterruptedException {
		AtomicInteger saved = new AtomicInteger();
		CountDownLatch start = new CountDownLatch(1);
		
		try (ExecutorService pool = Executors.newFixedThreadPool(16)){
			for (int i = 0; i < 16; i++) {
				pool.submit(() -> {
					start.await();
					if (store().compareAndSet(key, null, A, TTL)) {
						saved.incrementAndGet();
					}
					return null;
				});
			}
			start.countDown();
		}
		assertEquals(1, saved.get());
	}
	
	@Test
	@DisplayName("null과 0 이하의 유효 시간은 거부한다")
	void rejectsInvalidInput() {
		assertThrows(NullPointerException.class, () -> store().read(null));
    assertThrows(NullPointerException.class,
            () -> store().compareAndSet(null, null, A, TTL));
    assertThrows(NullPointerException.class,
            () -> store().compareAndSet(key, null, null, TTL));
    assertThrows(NullPointerException.class,
            () -> store().compareAndSet(key, null, A, null));
    assertThrows(IllegalArgumentException.class,
            () -> store().compareAndSet(key, null, A, Duration.ZERO));
	}
	
	@ParameterizedTest(name = "{index}번째 한도")
	@MethodSource("limitsAndAllowed")
	@DisplayName("알고리즘마다 정해진 횟수만 허용한다")
	void allowsExactlyLimit(List<Limit> limits, int expected) {
		assertEquals(expected, countAllowed(limiter(limits), 60));
	}

	static Stream<Limit> shortLimits() {
		Duration period = Duration.ofMillis(500);
		return Stream.of(
				Limit.fixedWindow(1, period),
				Limit.tokenBucket(1, period),
				Limit.slidingWindowLog(1, period),
				Limit.leakyBucket(1, period));
	}

	@ParameterizedTest(name = "{index}번째 한도")
	@MethodSource("shortLimits")
	@DisplayName("알려 준 시간만큼 기다리면 다시 허용한다")
	void allowsAgainAfterRetryAfter(Limit limit) throws InterruptedException {
		RateLimiter limiter = limiter(List.of(limit));
		assertTrue(limiter.tryAcquire(key).isAllowed());

		RateLimitResult rejected = limiter.tryAcquire(key);
		assertEquals(RateLimitResult.Outcome.REJECTED, rejected.outcome());

		pass(rejected.retryAfter());
		assertTrue(limiter.tryAcquire(key).isAllowed());
	}

	@Test
	@DisplayName("동시에 요청해도 한도를 정확히 지킨다")
	void keepsLimitUnderConcurrency() throws Exception {
		RateLimiter limiter = limiter(List.of(Limit.fixedWindow(50, Duration.ofHours(1))));
		AtomicInteger allowed = new AtomicInteger();

		try (ExecutorService pool = Executors.newFixedThreadPool(8)) {
			for (int i = 0; i < 8; i++) {
				pool.submit(() -> allowed.addAndGet(countAllowed(limiter, 10)));
			}
		}

		// 동시에 몰리면 충돌로 판정하지 못한 요청이 있을 수 있다. 남은 한도를 마저 써서 합계를 본다.
		allowed.addAndGet(countAllowed(limiter, 60));
		assertEquals(50, allowed.get());
	}
	
	@Test
	@DisplayName("값을 바꾸면 유효 시간도 새로 시작한다")
	void renewsTimeToLive() throws InterruptedException {
		assertTrue(store().compareAndSet(key, null, A, SHORT_TTL));
		assertTrue(store().compareAndSet(key, A, B, TTL));

		pass(SHORT_TTL);

		assertArrayEquals(B, store().read(key).state());
	}

	/** 쉬지 않고 불러 허용된 횟수를 센다. */
	private int countAllowed(RateLimiter limiter, int requests) {
		int allowed = 0;
		for (int i = 0; i < requests; i++) {
			if (limiter.tryAcquire(key).isAllowed()) {
				allowed++;
			}
		}
		return allowed;
	}

	/** 검증할 저장소로 한도를 적용한다. 느린 저장소도 검증할 수 있게 넉넉히 기다린다. */
	private RateLimiter limiter(List<Limit> limits) {
		return RateLimiters.builder()
				.policy(new RateLimitPolicy("contract", limits))
				.store(store())
				.storeTimeout(Duration.ofSeconds(10))
				.build()
				.get("contract");
	}
}
