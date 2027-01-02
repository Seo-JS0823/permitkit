package io.github.seojs0823.permitkit.redis;

import java.time.Duration;
import java.time.InstantSource;
import java.util.Scanner;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;

import io.github.seojs0823.permitkit.Limit;
import io.github.seojs0823.permitkit.RateLimitPolicy;
import io.github.seojs0823.permitkit.RateLimitType;
import io.github.seojs0823.permitkit.RateLimiter;
import io.github.seojs0823.permitkit.RateLimiters;
import io.lettuce.core.RedisClient;

/**
 * {@link MultipleServersTest}가 따로 띄우는 서버 한 대. 테스트와 다른 JVM에서 실행된다.
 * 
 * <p>준비가 끝나면 {@code READY}를 출력하고, 한 줄을 입력받으면 요청을 쏟아 낸 뒤 허용된
 * 횟수를 출력한다.
 */
final class ServerProcess {

	private static final int THREADS = 4;
	private static final int REQUESTS_PER_THREAD = 250;
	
	private ServerProcess() {}
	
	/**
	 * @param args 알고리즘, 요청 키, 이 서버의 시계가 어긋난 시간
	 */
	public static void main(String[] args) throws Exception {
		RateLimitType type = RateLimitType.valueOf(args[0]);
		String key = args[1];
		Duration clockOffset = Duration.parse(args[2]);
		
		RedisClient client = RedisClient.create("redis://localhost:6399");
		try (RedisRateLimitStore store = new RedisRateLimitStore(client)) {
			RateLimiter limiter = RateLimiters.builder()
					.policy(RateLimitPolicy.of("servers", createLimit(type)))
          .store(store)
          .storeTimeout(Duration.ofSeconds(10))
          .clock(InstantSource.offset(InstantSource.system(), clockOffset))
          .build()
          .get("servers");
			System.out.println("READY");
			new Scanner(System.in).nextLine();
			System.out.println(countAllowed(limiter, key));
		} finally {
			client.shutdown();
		}
	}
	
	private static Limit createLimit(RateLimitType type) {
		Duration day = Duration.ofDays(1);
		return switch (type) {
				case FIXED_WINDOW -> Limit.fixedWindow(300, day);
				case TOKEN_BUCKET -> Limit.tokenBucket(300, day);
				case SLIDING_WINDOW_LOG -> Limit.slidingWindowLog(300, day);
				case LEAKY_BUCKET -> Limit.leakyBucket(300, day);
		};
	}
	
	private static int countAllowed(RateLimiter limiter, String key) {
		AtomicInteger allowed = new AtomicInteger();
		AtomicInteger rejected = new AtomicInteger();
		try (ExecutorService pool = Executors.newFixedThreadPool(THREADS)) {
			for (int i = 0; i < THREADS; i++) {
				pool.submit(() -> {
					for (int j = 0; j < REQUESTS_PER_THREAD; j++) {
						switch (limiter.tryAcquire(key).outcome()) {
								case ALLOWED -> allowed.incrementAndGet();
								case REJECTED -> rejected.incrementAndGet();
								default -> {}
						}
					}
				});
			}
		}
		int missing = THREADS * REQUESTS_PER_THREAD - allowed.get() - rejected.get();
		if (missing > 0) {
			throw new IllegalStateException("requests without an answer: " + missing);
		}
		
		return allowed.get();
	}
}
