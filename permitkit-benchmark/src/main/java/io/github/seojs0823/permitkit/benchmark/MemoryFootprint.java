package io.github.seojs0823.permitkit.benchmark;

import java.time.Duration;
import java.time.Instant;
import java.util.concurrent.atomic.AtomicReference;

import org.openjdk.jol.info.GraphLayout;
import org.openjdk.jol.vm.VM;

import io.github.seojs0823.permitkit.Limit;
import io.github.seojs0823.permitkit.RateLimitPolicy;
import io.github.seojs0823.permitkit.RateLimitType;
import io.github.seojs0823.permitkit.RateLimiter;
import io.github.seojs0823.permitkit.RateLimiters;

/**
 * 만료된 상태를 정리한 뒤 메모리 저장소가 차지하는 크기를 잰다
 * 
 * <p>{@code RateLimiter}에서 닿는 객체의 크기만 더하므로, GC가 언제 일어났는지는 결과에
 * 영향을 주지 않는다. 합격 기준을 넘으면 예외로 끝난다.
 */
public final class MemoryFootprint {

	private static final int KEYS = 1_000_000;
	private static final int ROUNDS = 10;
	
	/**
	 * 정리한 뒤에 차지할 수 있는 최대 크기.
	 */
	private static final long MAX_BYTES = 10 * 1024 * 1024;
	
	/**
	 * 1회차보다 더 차지할 수 있는 최대 크기.
	 */
	private static final long MAX_GROWTH_BYTES = 1024;
	
	private MemoryFootprint() {}
	
	public static void main(String[] args) {
		int referenceBytes = (int) VM.current().sizeOfField("java.lang.Object");
		System.out.printf("Java %s, %s, reference %d bytes%n",
				Runtime.version(), System.getProperty("os.name"), referenceBytes);
		if (referenceBytes != 4) {
			throw new IllegalStateException("QA-07b requires compressed references");
		}
		
		for (RateLimitType type : RateLimitType.values()) {
			measure(type);
		}
		System.out.println("PASS");
	}
	
	private static void measure(RateLimitType type) {
		AtomicReference<Instant> now = new AtomicReference<>(Instant.EPOCH);
		RateLimiter limiter = RateLimiters.builder()
				.policy(RateLimitPolicy.of("memory", createLimit(type)))
				.clock(now::get)
				.build()
				.get("memory");
		limiter.tryAcquire("last");
		System.out.printf("%-20s start    %,12d bytes%n", type, sizeOf(limiter));
		
		long first = 0;
		for (int round = 1; round <= ROUNDS; round++) {
			for (int i = 0; i < KEYS; i++) {
				limiter.tryAcquire("round-" + round + "-user-" + i);
			}
			// 모두 만료되게 시계를 한 시간 돌린다. 정리는 다음 요청이 대신 한다.
			now.updateAndGet(time -> time.plus(Duration.ofHours(1)));
			limiter.tryAcquire("last");
			
			long size = sizeOf(limiter);
			System.out.printf("%-20s round %2d %,12d bytes%n", type, round, size);
			if (round == 1) {
				first = size;
			}
			check("QA-07b", size, MAX_BYTES);
			check("QA-07c", size - first, MAX_GROWTH_BYTES);
		}
	}
	
	private static long sizeOf(RateLimiter limiter) {
		return GraphLayout.parseInstance(limiter).totalSize();
	}
	
	private static void check(String name, long bytes, long max) {
		if (bytes > max) {
			throw new IllegalStateException(name + " failed: " + bytes + " > " + max + " bytes");
		}
	}
	
	private static Limit createLimit(RateLimitType type) {
		Duration period = Duration.ofSeconds(1);
		return switch (type) {
				case FIXED_WINDOW -> Limit.fixedWindow(100, period);
				case TOKEN_BUCKET -> Limit.tokenBucket(100, period);
				case SLIDING_WINDOW_LOG -> Limit.slidingWindowLog(100, period);
				case LEAKY_BUCKET -> Limit.leakyBucket(100, period);
		};
	}
}
