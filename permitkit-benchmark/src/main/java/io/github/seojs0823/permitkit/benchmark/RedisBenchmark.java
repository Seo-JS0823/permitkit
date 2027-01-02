package io.github.seojs0823.permitkit.benchmark;

import java.time.Duration;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.TimeUnit;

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
import org.openjdk.jmh.annotations.TearDown;
import org.openjdk.jmh.annotations.Threads;
import org.openjdk.jmh.annotations.Warmup;

import io.github.seojs0823.permitkit.Limit;
import io.github.seojs0823.permitkit.RateLimitPolicy;
import io.github.seojs0823.permitkit.RateLimitResult;
import io.github.seojs0823.permitkit.RateLimitType;
import io.github.seojs0823.permitkit.RateLimiter;
import io.github.seojs0823.permitkit.RateLimiters;
import io.github.seojs0823.permitkit.redis.RedisRateLimitStore;
import io.lettuce.core.RedisClient;
import io.lettuce.core.api.StatefulRedisConnection;

/**
 * Redis에서 판정 한 번에 걸리는 시간을 잰다.
 *
 * <p>목표는 Redis까지 오가는 시간을 빼고 p99 1밀리초 이하이다(품질 속성 QA-06). 오가는
 * 시간은 {@link #ping}으로 따로 잰다.
 */
@BenchmarkMode(Mode.SampleTime)
@OutputTimeUnit(TimeUnit.MICROSECONDS)
@Warmup(iterations = 3, time = 2)
@Measurement(iterations = 5, time = 2)
@Fork(1)
@Threads(4)
public class RedisBenchmark {

	private static final String REDIS_URI = "redis://localhost:6399";
	private static final int KEYS = 10_000;
	
	@State(Scope.Benchmark)
	public static class Connection {
		
		private RedisClient client;
		private StatefulRedisConnection<String, String> connection;
		
		@Setup
		public void setUp() {
			client = RedisClient.create(REDIS_URI);
			connection = client.connect();
		}
		
		@TearDown
		public void tearDown() {
			connection.close();
			client.shutdown();
		}
	}
	
	@State(Scope.Benchmark)
	public static class Limiter {
		
		@Param
		public RateLimitType type;
		
		private RedisClient client;
		private RedisRateLimitStore store;
		private RateLimiter limiter;
		
		@Setup
		public void setUp() {
			client = RedisClient.create(REDIS_URI);
			store = new RedisRateLimitStore(client);
			limiter = RateLimiters.builder()
					.policy(RateLimitPolicy.of("benchmark", createLimit()))
					.store(store)
					// 아주 느린 판정도 장애로 처리하지 않고 시간을 끝까지 재기 위해 10초
					.storeTimeout(Duration.ofSeconds(10))
					.build()
					.get("benchmark");
		}
		
		@TearDown
		public void tearDown() {
			store.close();
			client.shutdown();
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
	
	@Benchmark
	public String ping(Connection connection) {
		return connection.connection.sync().ping();
	}
	
	@Benchmark
	public RateLimitResult tryAcquire(Limiter limiter) {
		String key = "user-" + ThreadLocalRandom.current().nextInt(KEYS);
		RateLimitResult result = limiter.limiter.tryAcquire(key);
		
		result.failureCause().ifPresent(cause -> {
			throw new IllegalStateException("store failure during benchmark", cause);
		});
		
		return result;
	}
}
