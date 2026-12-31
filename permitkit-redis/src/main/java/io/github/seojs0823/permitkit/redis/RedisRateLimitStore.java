package io.github.seojs0823.permitkit.redis;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Objects;

import io.github.seojs0823.permitkit.RateLimitStore;
import io.github.seojs0823.permitkit.Limit;
import io.github.seojs0823.permitkit.internal.DecidingStore;
import io.github.seojs0823.permitkit.internal.algorithm.Judgment;
import io.lettuce.core.RedisClient;
import io.lettuce.core.ScriptOutputType;
import io.lettuce.core.api.StatefulRedisConnection;
import io.lettuce.core.codec.ByteArrayCodec;
import io.lettuce.core.codec.RedisCodec;
import io.lettuce.core.codec.StringCodec;

/**
 * Redis에 상태를 보관하는 {@link RateLimitStore} 구현체.
 * 
 * <p>같은 Redis를 사용하는 애플리케이션 인스턴스끼리 한도를 함께 쓴다. 비교와 저장은
 * Lua Script 하나로 실행하므로 그사이에 다른 명령이 끼어들 수 없다. 판정에 쓰는 시각도
 * Redis의 시각이다.
 * 
 * <p>연결 하나를 만들어 모든 요청이 함께 쓰며, 여러 스레드에서 동시에 호출해도 안전하다.
 * {@link #close()}는 이 저장소가 만든 연결만 닫는다. {@link RedisClient}는 만든 쪽에서
 * 종료해야 한다.
 * 
 * <p>Redis와 통신할 수 없으면 Lettuce의 비검사 예외를 그대로 던진다.
 */
public final class RedisRateLimitStore implements DecidingStore, AutoCloseable {

	/** 상태와 Redis의 시각을 한 번에 읽는다. */
	private static final String READ_SCRIPT = """
			return {redis.call('GET', KEYS[1]), redis.call('TIME')}
			""";
	
	/**
	 * ARGV[1]은 새 상태, ARGV[2]는 유효 시간(ms), ARGV[3]은 기대하는 상태다.
	 * 상태가 없기를 기대하면 ARGV[3]을 보내지 않는다.
	 * 저장된 값이 없을 때 GET의 결과는 false다.
	 */
	private static final String COMPARE_AND_SET_SCRIPT = """
			local current = redis.call('GET', KEYS[1])
			local expected = ARGV[3] or false
			if current ~= expected then
				return 0
			end
			redis.call('SET', KEYS[1], ARGV[1], 'PX', ARGV[2])
			return 1
			""";
	
	private final StatefulRedisConnection<String, byte[]> connection;
	private final RedisExecutor executor;
	
	/**
	 * Redis에 연결하여 저장소를 만든다.
	 * 
	 * @param client 연결을 만들 클라이언트
	 * @throws NullPointerException {@code client}가 {@code null}인 경우
	 */
	public RedisRateLimitStore(RedisClient client) {
		Objects.requireNonNull(client, "client");
		this.connection = client.connect(
				RedisCodec.of(StringCodec.UTF8, ByteArrayCodec.INSTANCE));
		this.executor = new RedisExecutor(connection);
	}

	@Override
	public void close() {
		connection.close();
	}
	
	/** 판정을 루아 스크립트 하나로 실행한다. 라이브러리 내부에서 호출한다. */
	@Override
	public Judgment decide(String key, List<Limit> limits) {
		return executor.decide(key, limits);
	}

	@Override
	public Snapshot read(String key) {
		Objects.requireNonNull(key, "key");
		
		List<?> result = connection.sync().eval(
				READ_SCRIPT, ScriptOutputType.MULTI, new String[] {key});
		byte[] state = (byte[]) result.get(0);
		List<?> time = (List<?>) result.get(1);
		long seconds = toLong(time.get(0));
		long micros = toLong(time.get(1));
		
		Instant storeTime = Instant.ofEpochSecond(seconds, micros * 1_000);
		
		return new Snapshot(state, storeTime);
	}

	@Override
	public boolean compareAndSet(String key, byte[] expected, byte[] next, Duration timeToLive) {
		Objects.requireNonNull(key, "key");
		Objects.requireNonNull(next, "next");
		Objects.requireNonNull(timeToLive, "timeToLive");
		if (!timeToLive.isPositive()) {
			throw new IllegalArgumentException("timeToLive must be positive: " + timeToLive);
		}
		
		byte[] millis = Long.toString(toMillisRoundedUp(timeToLive))
				.getBytes(StandardCharsets.UTF_8);
		byte[][] args = expected == null
				? new byte[][] {next, millis}
				: new byte[][] {next, millis, expected};
		
		Long saved = connection.sync().eval(
				COMPARE_AND_SET_SCRIPT, ScriptOutputType.INTEGER, new String[] {key}, args);
		
		return saved == 1;
	}
	
	/**
	 * 밀리초로 올림한다. 내림하면 상태가 예정보다 먼저 사라지고, 1밀리초보다 짧은 시간은
	 * Redis가 거부하는 0이 된다.
	 */
	private static long toMillisRoundedUp(Duration duration) {
		long millis = duration.toMillis();
		if (duration.compareTo(Duration.ofMillis(millis)) > 0) {
			millis++;
		}
		return millis;
	}
	
	private static long toLong(Object bytes) {
		return Long.parseLong(new String((byte[]) bytes, StandardCharsets.UTF_8));
	}
}
