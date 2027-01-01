package io.github.seojs0823.permitkit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.time.Duration;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * {@link Limit}의 생성 조건과 동등성을 검증한다.
 */
class LimitTest {

	@Test
	@DisplayName("허용량과 기간을 가진 한도를 만든다")
	void createsLimit() {
		Limit limit = Limit.fixedWindow(100, Duration.ofMinutes(1));
		
		assertEquals(100, limit.permits());
		assertEquals(Duration.ofMinutes(1), limit.period());
	}
	
	@Test
  @DisplayName("값이 같으면 같은 한도다")
  void equalsByValue() {
		assertEquals(
				Limit.fixedWindow(100, Duration.ofMinutes(1)),
        Limit.fixedWindow(100, Duration.ofMinutes(1))
    );
  }
	
	@Test
	@DisplayName("허용량이 0이하면 만들 수 없다")
	void rejectsNonPositivePermits() {
		assertThrows(
				IllegalArgumentException.class,
				() -> Limit.fixedWindow(0, Duration.ofMinutes(1))
		);
	}
	
	@Test
	@DisplayName("토큰 버킷의 허용량은 10억까지 만들 수 있다")
	void allowsMaxTokenBucketPermits() {
		Limit limit = Limit.tokenBucket(1_000_000_000L, Duration.ofSeconds(1));
		
		assertEquals(1_000_000_000L, limit.permits());
	}
	
	@Test
	@DisplayName("토큰 버킷의 허용량이 10억을 넘으면 만들 수 없다")
	void rejectsTooManyTokenBucketPermits() {
		assertThrows(
				IllegalArgumentException.class,
				() -> Limit.tokenBucket(1_000_000_001L, Duration.ofSeconds(1))
		);
	}
	
	@Test
	@DisplayName("기간이 0 이하면 만들 수 없다")
	void rejectsNonPositivePeriod() {
		assertThrows(
				IllegalArgumentException.class,
				()	 -> Limit.fixedWindow(100, Duration.ZERO)
		);
		
		assertThrows(
				IllegalArgumentException.class,
				() -> Limit.fixedWindow(100, Duration.ofSeconds(-1))
		);
	}
	
	@Test
	@DisplayName("값이 같아도 종류가 다르면 다른 한도다")
	void notEqualWhenTypeDiffers() {
		assertNotEquals(
				Limit.fixedWindow(100, Duration.ofMinutes(1)), Limit.tokenBucket(100, Duration.ofMinutes(1)));
	}
	
	@Test
	@DisplayName("버킷의 크기를 정하지 않으면 허용량과 같다")
	void usesPermitsAsDefaultBurst() {
		assertEquals(60, Limit.tokenBucket(60, Duration.ofMinutes(1)).burst());
		assertEquals(
				Limit.tokenBucket(60, Duration.ofMinutes(1)),
				Limit.tokenBucket(60, Duration.ofMinutes(1), 60));
	}

	@Test
	@DisplayName("버킷의 크기가 다르면 다른 한도다")
	void notEqualWhenBurstDiffers() {
		assertNotEquals(
				Limit.tokenBucket(60, Duration.ofMinutes(1), 10),
				Limit.tokenBucket(60, Duration.ofMinutes(1), 20));
	}

	@Test
	@DisplayName("버킷의 크기는 1부터 10억까지 만들 수 있다")
	void rejectsInvalidBurst() {
		assertThrows(
				IllegalArgumentException.class,
				() -> Limit.tokenBucket(60, Duration.ofMinutes(1), 0));
		assertThrows(
				IllegalArgumentException.class,
				() -> Limit.tokenBucket(60, Duration.ofMinutes(1), 1_000_000_001L));
	}
}
