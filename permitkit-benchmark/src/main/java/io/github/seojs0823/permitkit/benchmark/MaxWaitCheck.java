package io.github.seojs0823.permitkit.benchmark;

import java.time.Duration;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import io.github.seojs0823.permitkit.Limit;
import io.github.seojs0823.permitkit.RateLimitPolicy;
import io.github.seojs0823.permitkit.RateLimitResult;
import io.github.seojs0823.permitkit.RateLimitStore;
import io.github.seojs0823.permitkit.RateLimiter;
import io.github.seojs0823.permitkit.RateLimiters;

/**
 * 느린 저장소를 쓰면서 기다리는 요청이 최대 대기 시간 + 50ms 안에 끝나는지 잰다(품질 속성 QA-10).
 *
 * <p>합격 기준을 넘으면 예외로 끝난다.
 */
public final class MaxWaitCheck {

	private static final Duration MAX_WAIT = Duration.ofMillis(300);
	private static final long MAX_MILLIS = MAX_WAIT.toMillis() + 50;

	/** 저장소에 한 번 다녀오는 시간. 판정 한 번에 최대 두 번 다녀온다. */
	private static final Duration STORE_DELAY = Duration.ofMillis(40);

	private MaxWaitCheck() {}

	public static void main(String[] args) throws Exception {
		List<Future<Long>> requests = new ArrayList<>();
		try (ExecutorService pool = Executors.newFixedThreadPool(20)) {
			// 기다리는 시간을 조금씩 다르게 해서, 최대 시간 직전에 깨어나는 요청을 만든다.
			for (int period = 100; period <= 500; period++) {
				RateLimiter limiter = createLimiter(Duration.ofMillis(period));
				requests.add(pool.submit(() -> measure(limiter)));
			}
		}

		long[] millis = new long[requests.size()];
		for (int i = 0; i < millis.length; i++) {
			millis[i] = requests.get(i).get();
		}
		Arrays.sort(millis);
		System.out.printf("requests %d, p50 %dms, p99 %dms, max %dms%n", millis.length,
				millis[millis.length / 2], millis[millis.length * 99 / 100],
				millis[millis.length - 1]);
		if (millis[millis.length - 1] > MAX_MILLIS) {
			throw new IllegalStateException("QA-10 failed: max > " + MAX_MILLIS + "ms");
		}
		System.out.println("PASS");
	}

	private static long measure(RateLimiter limiter) throws InterruptedException {
		limiter.tryAcquire("user");

		long startedAt = System.nanoTime();
		RateLimitResult result = limiter.tryAcquire("user", MAX_WAIT);
		long elapsed = Duration.ofNanos(System.nanoTime() - startedAt).toMillis();

		if (result.outcome() == RateLimitResult.Outcome.STORE_FAILURE) {
			throw new IllegalStateException("unexpected store failure", result.failureCause().get());
		}
		return elapsed;
	}

	private static RateLimiter createLimiter(Duration period) {
		return RateLimiters.builder()
				.policy(RateLimitPolicy.of("wait", Limit.tokenBucket(1, period)))
				.store(new SlowStore())
				.storeTimeout(Duration.ofSeconds(5))
				.build()
				.get("wait");
	}

	/** 다녀올 때마다 일정한 시간이 걸리는 저장소. 짧게 쓰고 버리므로 만료는 무시한다. */
	private static final class SlowStore implements RateLimitStore {

		private final Map<String, byte[]> states = new ConcurrentHashMap<>();

		@Override
		public Snapshot read(String key) {
			delay();
			return new Snapshot(states.get(key), null);
		}

		@Override
		public boolean compareAndSet(
				String key, byte[] expected, byte[] next, Duration timeToLive) {
			delay();
			// 키 하나를 한 번에 한 요청만 쓰므로 비교하지 않고 저장한다.
			states.put(key, next);
			return true;
		}

		private static void delay() {
			try {
				Thread.sleep(STORE_DELAY);
			} catch (InterruptedException e) {
				throw new IllegalStateException(e);
			}
		}
	}
}