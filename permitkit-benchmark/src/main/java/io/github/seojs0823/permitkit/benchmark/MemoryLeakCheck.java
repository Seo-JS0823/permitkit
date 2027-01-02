package io.github.seojs0823.permitkit.benchmark;

import java.time.Duration;
import java.time.Instant;
import java.util.concurrent.atomic.AtomicReference;

import io.github.seojs0823.permitkit.Limit;
import io.github.seojs0823.permitkit.RateLimitPolicy;
import io.github.seojs0823.permitkit.RateLimiter;
import io.github.seojs0823.permitkit.RateLimiters;

/**
 * 작은 메모리에서 키 100만 개를 서른 번 쓰고 버려도 버티는지 확인한다(품질 속성 QA-07d).
 *
 * <p>통과해도 누수가 전혀 없다는 뜻은 아니다. 아주 조금씩 새는 것은 서른 번 안에 드러나지
 * 않으므로 {@link MemoryFootprint}와 함께 본다.
 */
public final class MemoryLeakCheck {

	private static final int KEYS = 1_000_000;
	private static final int ROUNDS = 30;

	private MemoryLeakCheck() {}

	public static void main(String[] args) {
		AtomicReference<Instant> now = new AtomicReference<>(Instant.EPOCH);
		// 기록이 큰 알고리즘으로 확인한다.
		RateLimiter limiter = RateLimiters.builder()
				.policy(RateLimitPolicy.of("leak", Limit.slidingWindowLog(100, Duration.ofSeconds(1))))
				.clock(now::get)
				.build()
				.get("leak");

		for (int round = 1; round <= ROUNDS; round++) {
			for (int i = 0; i < KEYS; i++) {
				limiter.tryAcquire("round-" + round + "-user-" + i);
			}
			// 모두 만료되게 시계를 한 시간 돌린다. 정리는 다음 요청이 대신 한다.
			now.updateAndGet(time -> time.plus(Duration.ofHours(1)));
			limiter.tryAcquire("last");
			System.out.println("round " + round + " ok");
		}
	}
}