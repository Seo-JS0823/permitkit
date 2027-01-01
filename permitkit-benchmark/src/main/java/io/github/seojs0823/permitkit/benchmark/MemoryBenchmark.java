package io.github.seojs0823.permitkit.benchmark;

import java.time.Duration;
import java.time.Instant;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;

import org.openjdk.jmh.annotations.Benchmark;
import org.openjdk.jmh.annotations.BenchmarkMode;
import org.openjdk.jmh.annotations.Fork;
import org.openjdk.jmh.annotations.Measurement;
import org.openjdk.jmh.annotations.Mode;
import org.openjdk.jmh.annotations.OutputTimeUnit;
import org.openjdk.jmh.annotations.Param;
import org.openjdk.jmh.annotations.Scope;
import org.openjdk.jmh.annotations.Setup;
import org.openjdk.jmh.annotations.State;
import org.openjdk.jmh.annotations.Threads;
import org.openjdk.jmh.annotations.Warmup;

import io.github.seojs0823.permitkit.Limit;
import io.github.seojs0823.permitkit.RateLimitPolicy;
import io.github.seojs0823.permitkit.RateLimitResult;
import io.github.seojs0823.permitkit.RateLimitType;
import io.github.seojs0823.permitkit.RateLimiter;
import io.github.seojs0823.permitkit.RateLimiters;

/**
 * 메모리에서 판정 한 번에 걸리는 시간을 잰다.
 * 
 * <p>목표는 활성 키 10,000개에서 p99 10마이크로초 이하이다.
 */
@BenchmarkMode(Mode.SampleTime)
@OutputTimeUnit(TimeUnit.MICROSECONDS)
@Warmup(iterations = 3, time = 2)
@Measurement(iterations = 5, time = 2)
@Fork(1)
@Threads(4)
public class MemoryBenchmark {

	private static final int KEYS = 10_000;
	
	/** 미리 만들어 둔 키 목록. */
	@State(Scope.Benchmark)
	public static class Keys {
		
		private final String[] keys = new String[KEYS];
		
		@Setup
		public void setUp() {
			for (int i = 0; i < KEYS; i++) {
				keys[i] = "user-" + i;
			}
		}
		
		String random() {
			return keys[ThreadLocalRandom.current().nextInt(KEYS)];
		}
	}
	
	/**
	 * 알고리즘마다 하나씩 만드는 RateLimiter.
	 * 
	 * <p>요청 한 번마다 시계를 1마이크로초씩 돌린다. 컴퓨터가 빠르든 느리든 키 하나에 1초에
	 * 평균 100번씩 요청하게 되어, 허용과 거부의 비율이 거의 달라지지 않는다.
	 */
	@State(Scope.Benchmark)
	public static class Limiter {
		
		private static final long NANOS_PER_REQUEST = 1_000;
		
		@Param
		public RateLimitType type;
		
		private final AtomicLong nanos = new AtomicLong();
		private RateLimiter limiter;
		
		@Setup
		public void setUp() {
			limiter = RateLimiters.builder()
					.policy(RateLimitPolicy.of("benchmark", createLimit()))
					.clock(() -> Instant.ofEpochSecond(0, nanos.get()))
					.build()
					.get("benchmark");
		}
		
		RateLimitResult request(String key) {
			nanos.addAndGet(NANOS_PER_REQUEST);
			return limiter.tryAcquire(key);
		}
		
		private Limit createLimit() {
			Duration period = Duration.ofSeconds(1);
			return switch (type) {
					case FIXED_WINDOW -> Limit.fixedWindow(100, period);
					case TOKEN_BUCKET -> Limit.tokenBucket(100, period);
					case SLIDING_WINDOW_LOG -> Limit.slidingWindowLog(100, period);
					case LEAKY_BUCKET -> Limit.leakyBucket(100, period);
			};
		}
	}
	
	/** 키만 고른다. 재는 일 자체에 드는 시간을 보여 준다. */
	@Benchmark
	public String baseline(Keys keys) {
		return keys.random();
	}
	
	/** 키를 골라 한 번 판정한다. */
	@Benchmark
	public RateLimitResult tryAcquire(Keys keys, Limiter limiter) {
		return limiter.request(keys.random());
	}
}
