package io.github.seojs0823.permitkit.spring.boot;

import java.time.Duration;
import java.util.List;
import java.util.Objects;
import java.util.function.Supplier;

import org.springframework.beans.factory.DisposableBean;
import org.springframework.context.SmartLifecycle;

import io.github.seojs0823.permitkit.Limit;
import io.github.seojs0823.permitkit.internal.DecidingStore;
import io.github.seojs0823.permitkit.internal.algorithm.Judgment;
import io.github.seojs0823.permitkit.redis.RedisRateLimitStore;
import io.lettuce.core.RedisClient;

/**
 * 애플리케이션이 멈추면 Redis 연결을 닫고, 다시 시작하면 새로 연결하는 저장소.
 * 
 * <p>Spring은 다시 시작할 때 {@link RedisClient}를 새로 만들 수 있으므로, 처음 받은 것을
 * 계속 쓰지 않고 시작할 때마다 다시 얻는다. 멈춰 있는 동안의 호출은 바로 실패한다.
 */
final class RestartableRedisStore implements DecidingStore, SmartLifecycle, DisposableBean {

	private final Supplier<RedisClient> clients;
	private final int phase;
	
	/** 멈춰 있으면 {@code null}. */
	private volatile RedisRateLimitStore store;
	
	RestartableRedisStore(Supplier<RedisClient> clients, int clientPhase) {
		this.clients = Objects.requireNonNull(clients, "clients");
		this.phase = Math.max(clientPhase, clientPhase + 1); // 넘치면 그대로 둔다.
		start();
	}

	@Override
	public Snapshot read(String key) {
		return running().read(key);
	}

	@Override
	public boolean compareAndSet(String key, byte[] expected, byte[] next, Duration timeToLive) {
		return running().compareAndSet(key, expected, next, timeToLive);
	}

	@Override
	public void start() {
		if (store == null) {
			store = new RedisRateLimitStore(clients.get());
		}
	}

	@Override
	public void stop() {
		RedisRateLimitStore current = store;
		if (current != null) {
			store = null;
			current.close();
		}
	}

	@Override
	public boolean isRunning() {
		return store != null;
	}
	
	@Override
	public int getPhase() {
		return phase;
	}

	/** 시작하다가 실패하면 {@link #stop()}이 불리지 않으므로 여기서 닫는다. */
	@Override
	public void destroy() {
		stop();
	}

	@Override
	public Judgment decide(String key, List<Limit> limits) {
		return running().decide(key, limits);
	}
	
	private RedisRateLimitStore running() {
		RedisRateLimitStore current = store;
		if (current == null) {
			throw new IllegalStateException("redis store is stopped");
		}
		return current;
	}
}
