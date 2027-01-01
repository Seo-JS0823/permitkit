package io.github.seojs0823.permitkit.redis;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

import io.github.seojs0823.permitkit.Limit;
import io.github.seojs0823.permitkit.internal.algorithm.Judgment;
import io.lettuce.core.RedisNoScriptException;
import io.lettuce.core.ScriptOutputType;
import io.lettuce.core.api.StatefulRedisConnection;
import io.lettuce.core.api.sync.RedisCommands;

/**
 * 읽기, 판정, 저장을 Redis 안에서 한 번에 실행한다.
 * 
 * <p>스크립트가 실행되는 동안 다른 명령이 끼어들 수 없으므로 충돌과 재시도가 없고,
 * 판정 한 번에 Redis를 한 번만 오간다. 여러 스레드가 공유할 수 있다.
 * 
 * @see LuaScripts
 */
final class RedisExecutor {

	/**
	 * 판정 한 번의 결과.
	 * 
	 * @param allowed 요청을 허용하면 {@code true}
	 * @param retryAfter 다시 시도할 수 있을 때까지 남은 시간. 허용했으면 0
	 */
	record Result(boolean allowed, Duration retryAfter) implements Judgment {}
	
	private final StatefulRedisConnection<String, byte[]> connection;
	
	private final String scriptSha;
	
	RedisExecutor(StatefulRedisConnection<String, byte[]> connection) {
		this.connection = Objects.requireNonNull(connection, "connection");
		this.scriptSha = connection.sync().digest(LuaScripts.DECIDE);
	}
	
	Result decide(String key, List<Limit> limits) {
		// 시각을 비워 보내면 스크립트가 Redis의 시계를 읽는다.
		return run(key, limits, "");
	}
	
	Result decide(String key, List<Limit> limits, Instant now) {
		long nowMicros = ChronoUnit.MICROS.between(Instant.EPOCH, now);
		return run(key, limits, Long.toString(nowMicros));
	}
	
	/** 중괄호 안이 같은 키는 Redis Cluster 에서도 같은 노드에 저장 */
	static String stateKey(String key, int index) {
		return "{" + key + "}:" + index;
	}
	
	private Result run(String key, List<Limit> limits, String now) {
		String[] keys = new String[limits.size()];
		List<byte[]> args = new ArrayList<>();
		args.add(bytes(now));
		for (int i = 0; i < limits.size(); i++) {
			Limit limit = limits.get(i);
			keys[i] = stateKey(key, i);
			args.add(bytes(limit.type().name()));
			args.add(bytes(Long.toString(limit.permits())));
			args.add(bytes(Long.toString(toMicros(limit.period()))));
			args.add(bytes(Long.toString(limit.burst())));
		}
		
		List<Long> result = runScript(keys, args.toArray(new byte[0][]));
		return new Result(result.get(0) == 1, Duration.of(result.get(1), ChronoUnit.MICROS));
	}
	
	/** 짧은 이름으로 실행하고, Redis가 스크립트를 모르면 전체를 보낸다. */
	private List<Long> runScript(String[] keys, byte[][] args) {
		RedisCommands<String, byte[]> commands = connection.sync();
		try {
			return commands.evalsha(scriptSha, ScriptOutputType.MULTI, keys, args);
		} catch (RedisNoScriptException e) {
			return commands.eval(LuaScripts.DECIDE, ScriptOutputType.MULTI, keys, args);
		}
	}
	
	/** 마이크로초로 올림한다. 내림하면 기간이 예정보다 짧아진다. */
	private static long toMicros(Duration period) {
		return Math.ceilDiv(period.toNanos(), 1_000);
	}
	
	private static byte[] bytes(String text) {
		return text.getBytes(StandardCharsets.UTF_8);
	}
}
