package io.github.seojs0823.permitkit.redis;

import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Semaphore;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

import io.lettuce.core.RedisChannelHandler;
import io.lettuce.core.RedisClient;
import io.lettuce.core.RedisConnectionStateListener;
import io.lettuce.core.RedisFuture;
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
 * <p>끊겼다는 신호 없이 죽은 연결은 {@code PING}에 대답하는지로 알아낸다.
 * 
 * <p>여러 스레드가 공유할 수 있다.
 */
final class RedisConnector implements AutoCloseable {

	private static final long FIRST_MAX_DELAY_MILLIS = 10;
	private static final long LAST_MAX_DELAY_MILLIS = 1_000;
	
	/** {@code PING}을 보내는 간격이자, 대답을 기다리는 시간. */
	private static final long HEARTBEAT_MILLIS = 1_000;
	private static final long LAST_PONG_MILLIS = 100;
	
	/** 새 연결 하나를 기다리는 시간. */
	private static final long CONNECT_MILLIS = 2_000;
	/** 기다리기를 포기했지만 아직 끝나지 않은 연결 시도의 최대 개수. */
	private static final int MAX_CONNECTING = 30;
	
	/** 연결과, 그 연결로 판정하는 실행기. */
	record Session(StatefulRedisConnection<String, byte[]> connection, RedisExecutor executor) {}
	
	private final Semaphore connecting = new Semaphore(MAX_CONNECTING);
	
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
		Thread.ofVirtual().name("permitkit-redis-heartbeat").start(this::heartbeat);
	}
	
	/**
	 * 지금의 연결. 끊겨 있으면 이 연결에 보낸 명령은 바로 실패한다.
	 */
	Session session() {
		return session;
	}

	@Override
	public void close() {
		synchronized (this) {
			closed = true;			
		}
		session.connection().close();
	}
	
	private Session connect() {
		StatefulRedisConnection<String, byte[]> connection = client.connect(
				RedisCodec.of(StringCodec.UTF8, ByteArrayCodec.INSTANCE));
		return new Session(connection, new RedisExecutor(connection));
	}
	
	private Session connectInTime() {
		if (!connecting.tryAcquire()) {
			throw new IllegalStateException("too many unfinished connection attempts");
		}
		CompletableFuture<Session> attempt = new CompletableFuture<>();
		Thread.ofVirtual().name("permitkit-redis-connect").start(() -> {
			try {
				Session fresh = connect();
				if (!attempt.complete(fresh)) {
					fresh.connection().closeAsync();
				}
			} catch (RuntimeException e) {
				attempt.completeExceptionally(e);
			} finally {
				connecting.release();
			}
		});
		return attempt.orTimeout(CONNECT_MILLIS, TimeUnit.MILLISECONDS).join();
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
	private void replace(Session old) {
		long maxDelay = FIRST_MAX_DELAY_MILLIS;
		while (session == old && !isStopped()) {
			try {
				Thread.sleep(ThreadLocalRandom.current().nextLong(maxDelay) + 1);
				swap(old, connectInTime());
			} catch (InterruptedException e) {
				return;
			} catch (RuntimeException e) {
				// 아직 돌아오지 않아 조금 더 오래 기다렸다가 다시 건다.
				maxDelay = Math.min(maxDelay * 2, LAST_MAX_DELAY_MILLIS);
			}
		}
	}
	
	/**
	 * 1초마다 {@code PINT}을 보내, 끊겼다는 신호 없이 죽은 연결을 찾아 바꾼다.
	 */
	private void heartbeat() {
		while (!isStopped()) {
			try {
				Thread.sleep(HEARTBEAT_MILLIS);
				replaceIfSilent(session);
			} catch (InterruptedException e) {
				return;
			} catch (RuntimeException e) {
				// 새로 연결하지도 못했다면 다음 차례에 다시 확인한다.
			}
		}
	}
	
	
	private void replaceIfSilent(Session current) throws InterruptedException {
		if (!current.connection().isOpen()) {
			// 끊긴 것을 이미 알고 있으면 replace가 바꾼다.
			return;
		}
		RedisFuture<String> pong = current.connection().async().ping();
		if (pong.await(HEARTBEAT_MILLIS, TimeUnit.MILLISECONDS)) {
			return;
		}
		
		Session fresh = connectInTime();
		// Redis가 잠깐 느렸을 뿐이면, 새 연결이 대답할 때쯤 지금 연결의 대답도 와 있다.
		if (pong.await(LAST_PONG_MILLIS, TimeUnit.MILLISECONDS)) {
			fresh.connection().closeAsync();
			return;
		}
		swap(current, fresh);
		current.connection().closeAsync();
	}
	
	/**
	 * 지금 연결이 {@code old}일 때만 {@code fresh}로 바꾼다. 그사이 다른 쪽이 먼저 바꿨거나
	 * 저장소를 닫았으면 {@code fresh}를 버린다.
	 */
	private void swap(Session old, Session fresh) {
		synchronized (this) {
			if (!closed && session == old) {
				session = fresh;
			}
		}
		if (session == fresh) {
			watch(fresh);
		}
		else {
			fresh.connection().closeAsync();
		}
	}
	
	/** 저장소를 닫았거나 {@link RedisClient}가 종료되어, 다시는 연결할 필요가 없는지 확인한다. */
	private boolean isStopped() {
		return closed || client.getResources().eventExecutorGroup().isShuttingDown();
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
			if (!closed && session == current && started.compareAndSet(false, true)) {
				// 다른 스레드에 맡기면 Lettuce가 먼저 다시 연결해, 대답을 못 받은 명령을 또 보낼 수 있다.
				current.connection().closeAsync();
				Thread.ofVirtual().name("permitkit-redis-reconnect").start(() -> replace(current));
			}
		}
	}
}
