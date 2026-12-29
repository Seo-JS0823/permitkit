package io.github.seojs0823.permitkit.storetest;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Duration;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import io.github.seojs0823.permitkit.RateLimitStore;

/**
 * {@link RateLimitStore} 구현체가 저장소 계약을 준수하는지 검증하는 추상 테스트.
 * 
 * <p>조건부 저장, 키의 분리, 만료, 배열의 방어적 복사, 동시 저장 시의 원자성을 검증한다.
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
}
