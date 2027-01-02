package io.github.seojs0823.permitkit.redis;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.time.Duration;
import java.util.concurrent.atomic.AtomicInteger;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import io.lettuce.core.ClientOptions;
import io.lettuce.core.RedisClient;
import io.lettuce.core.RedisURI;
import io.lettuce.core.api.StatefulRedisConnection;
import io.lettuce.core.codec.RedisCodec;

/**
 * {@link RedisConnector}가 드문 순간에도 연결을 되찾고, 필요 없으면 멈추는지 확인한다.
 * {@code localhost:6399}에 Redis가 떠 있어야 한다.
 */
class RedisConnectorTest {

	/** 연결을 시도한 횟수를 세고, 원하면 처음 연결하자마자 선을 뽑는 클라이언트. */
	private static final class TestClient extends RedisClient {

		private final AtomicInteger attempts = new AtomicInteger();
		private final UnstableNetwork network;
		private final boolean dropFirst;

		TestClient(UnstableNetwork network, boolean dropFirst) {
			super(null, RedisURI.create(network.uri()));
			this.network = network;
			this.dropFirst = dropFirst;
			// Lettuce가 대신 연결하지 않게 하여, 우리 코드가 다시 연결하는지 본다.
			setOptions(ClientOptions.builder().autoReconnect(false).build());
		}

		@Override
		public <K, V> StatefulRedisConnection<K, V> connect(RedisCodec<K, V> codec) {
			int attempt = attempts.incrementAndGet();
			StatefulRedisConnection<K, V> connection = super.connect(codec);
			if (dropFirst && attempt == 1) {
				try {
					network.disconnect();
				} catch (IOException e) {
					throw new UncheckedIOException(e);
				}
				while (connection.isOpen()) {
					Thread.onSpinWait();
				}
			}
			return connection;
		}

		void stop() {
			shutdown(Duration.ZERO, Duration.ofSeconds(1));
		}
	}

	@Test
	@DisplayName("연결하자마자 끊겨도 다시 연결한다")
	void reconnectsWhenDroppedRightAfterConnecting() throws Exception {
		try (UnstableNetwork network = new UnstableNetwork()) {
			TestClient client = new TestClient(network, true);
			try (RedisConnector connector = new RedisConnector(client)) {
				network.reconnect();

				assertTrue(opensWithin(connector, Duration.ofSeconds(5)));
			} finally {
				client.stop();
			}
		}
	}

	@Test
	@DisplayName("RedisClient가 종료되면 다시 연결하기를 멈춘다")
	void stopsWhenClientIsShutDown() throws Exception {
		try (UnstableNetwork network = new UnstableNetwork()) {
			TestClient client = new TestClient(network, false);
			try (RedisConnector connector = new RedisConnector(client)) {
				client.stop();
				Thread.sleep(500);
				int attempts = client.attempts.get();

				// 기다리는 시간은 길어야 1초이므로, 멈추지 않았다면 그사이에 늘어난다.
				Thread.sleep(2_500);

				assertEquals(attempts, client.attempts.get());
			}
		}
	}

	@Test
	@DisplayName("대답 없는 연결은 한 번만 바꾸고 닫는다")
	void replacesSilentConnectionOnce() throws Exception {
		try (UnstableNetwork network = new UnstableNetwork()) {
			TestClient client = new TestClient(network, false);
			try (RedisConnector connector = new RedisConnector(client)) {
				RedisConnector.Session old = connector.session();

				network.silence();
				Thread.sleep(5_000);

				assertNotSame(old, connector.session());
				assertTrue(connector.session().connection().isOpen());
				assertFalse(old.connection().isOpen());
				assertEquals(2, client.attempts.get()); // 처음 연결과 교체
			} finally {
				client.stop();
			}
		}
	}

	@Test
	@DisplayName("Redis가 모두에게 느리면 연결을 바꾸지 않는다")
	void keepsConnectionWhenRedisIsSlow() throws Exception {
		try (UnstableNetwork network = new UnstableNetwork()) {
			TestClient client = new TestClient(network, false);
			try (RedisConnector connector = new RedisConnector(client)) {
				RedisConnector.Session old = connector.session();

				network.delayResponses(1_500);
				Thread.sleep(5_000);
				network.delayResponses(0);
				Thread.sleep(2_000);

				assertSame(old, connector.session());
				assertTrue(old.connection().isOpen());
				assertTrue(client.attempts.get() > 1); // 새로 걸어 보기는 했다.
			} finally {
				client.stop();
			}
		}
	}
	
	private static boolean opensWithin(RedisConnector connector, Duration limit)
			throws InterruptedException {
		long deadline = System.nanoTime() + limit.toNanos();
		while (System.nanoTime() < deadline) {
			if (connector.session().connection().isOpen()) {
				return true;
			}
			Thread.sleep(20);
		}
		return false;
	}
}