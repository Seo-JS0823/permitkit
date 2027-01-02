package io.github.seojs0823.permitkit.redis;

import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.atomic.AtomicBoolean;

import io.lettuce.core.RedisChannelHandler;
import io.lettuce.core.RedisClient;
import io.lettuce.core.RedisConnectionStateListener;
import io.lettuce.core.api.StatefulRedisConnection;
import io.lettuce.core.codec.ByteArrayCodec;
import io.lettuce.core.codec.RedisCodec;
import io.lettuce.core.codec.StringCodec;

/**
 * 연결 하나를 유지하고, 끊기면 버린 뒤 새로 연결한다.
 * 
 * <p>Lettuce도 스스로 다시 연결하지만 그대로 쓰지 않는다. 기다리는 시간이 30초까지 늘어나
 * 늦게 돌아오고, 끊긴 동안 쌓인 명령을 뒤늦게 실행하여 이미 거부한 요청이 한도를 쓰기
 * 때문이다. 끊긴 연결을 닫으면 쌓인 명령은 버려지고, 그 뒤 명령은 바로 실패한다.
 * 
 * <p>여러 스레드가 공유할 수 있다.
 */
final class RedisConnector implements AutoCloseable {

	private static final long FIRST_MAX_DELAY_MILLIS = 10;
	private static final long LAST_MAX_DELAY_MILLIS = 1_000;
	
	/** 연결과, 그 연결로 판정하는 실행기. */
	record Session(StatefulRedisConnection<String, byte[]> connection, RedisExecutor executor) {}
	
	private final RedisClient client;
	private volatile Session session;
	private volatile boolean closed;
	
	/**
	 * 처음 연결하지 못하면 Lettuce의 예외를 그대로 던진다.
	 */
	RedisConnector(RedisClient client) {
		this.client = client;
		this.session = connect();
		watch(session);
	}
	
	/**
	 * 지금의 연결. 끊겨 있으면 이 연결에 보낸 명령은 바로 실패한다.
	 */
	Session session() {
		return session;
	}

	@Override
	public void close() {
		closed = true;
		session.connection().close();
	}
	
	private Session connect() {
		StatefulRedisConnection<String, byte[]> connection = client.connect(
				RedisCodec.of(StringCodec.UTF8, ByteArrayCodec.INSTANCE));
		return new Session(connection, new RedisExecutor(connection));
	}
	
	/**
	 * 연결이 끊기면 교체하도록 지켜본다.
	 * 
	 * <p>교체가 이 연결을 볼 수 있도록, {@code session}에 넣은 뒤에 부른다.
	 */
	private void watch(Session current) {
		ReplaceOnDisconnect listener = new ReplaceOnDisconnect(current);
		current.connection().addListener(listener);
		if (!current.connection().isOpen()) {
			// 지켜보기 전에 이미 끊겼으면 알림이 오지 않으므로 직접 시작한다.
			listener.start();
		}
	}
	
	/**
	 * 성공할 때까지 새로 연결한다. 끊긴 연결은 이미 닫은 뒤에 부른다.
	 */
	private void replace() {
		long maxDelay = FIRST_MAX_DELAY_MILLIS;
		while (!closed) {
			try {
				Thread.sleep(ThreadLocalRandom.current().nextLong(maxDelay) + 1);
				session = connect();
				watch(session);
				break;
			} catch (InterruptedException e) {
				return;
			} catch (RuntimeException e) {
				if (client.getResources().eventExecutorGroup().isShuttingDown()) {
					// RedisClient가 종료되어 다시는 연결할 수 없다.
					return;
				}
				// 아직 돌아오지 않아 조금 더 오래 기다렸다가 다시 건다.
				maxDelay = Math.min(maxDelay * 2, LAST_MAX_DELAY_MILLIS);
			}
		}
		if (closed) {
			session.connection().close();
		}
	}
	
	/**
	 * 연결 하나를 지켜보다가, 처음 끊겼을 때 한 번만 교체를 시작한다.
	 */
	private final class ReplaceOnDisconnect implements RedisConnectionStateListener {
		
		private final Session current;
		private final AtomicBoolean started = new AtomicBoolean();
		
		ReplaceOnDisconnect(Session current) {
			this.current = current;
		}
		
		@Override
		public void onRedisDisconnected(RedisChannelHandler<?, ?> connection) {
			start();
		}
		
		void start() {
			if (!closed && started.compareAndSet(false, true)) {
				// 다른 스레드에 맡기면 Lettuce가 먼저 다시 연결해, 대답을 못 받은 명령을 또 보낼 수 있다.
				current.connection().closeAsync();
				Thread.ofVirtual().name("permitkit-redis-reconnect").start(RedisConnector.this::replace);
			}
		}
	}
}
