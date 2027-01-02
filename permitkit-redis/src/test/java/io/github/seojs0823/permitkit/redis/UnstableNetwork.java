package io.github.seojs0823.permitkit.redis;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicReference;

/**
 * 라이브러리와 Redis 사이에 끼어, 네트워크 장애를 흉내 내는 중계기.
 * 
 * <p>Redis를 직접 끄지 않으므로 같은 Redis를 쓰는 다른 테스트에 영향을 주지 않는다.
 */
final class UnstableNetwork implements AutoCloseable{

	private static final int REDIS_PORT = 6399;
	
	private final AtomicReference<Runnable> onNextResponse = new AtomicReference<>();
	private final Set<Socket> sockets = ConcurrentHashMap.newKeySet();
	private final int port;
	private volatile long delayMillis;
	private volatile ServerSocket entrance;
	
	UnstableNetwork() throws IOException {
		this.entrance = open(0);
		this.port = entrance.getLocalPort();
	}
	
	String uri() {
		return "redis://localhost:" + port;
	}
	
	void delayResponses(long millis) {
		delayMillis = millis;
	}
	
	/**
	 * 다음 응답을 전하지 않고 그 연결만 끊는다. 바로 다시 연결할 수 있다.
	 * 
	 * @param beforeDrop 끊기 직전에 할 일
	 */
	void dropNextResponse(Runnable beforeDrop) {
		onNextResponse.set(beforeDrop);
	}
	
	void disconnect() throws IOException {
		entrance.close();
		for (Socket socket : sockets) {
			socket.close();
		}
	}
	
	void reconnect() throws IOException {
		entrance = open(port);
	}

	@Override
	public void close() throws Exception {
		disconnect();
	}
	
	private ServerSocket open(int port) throws IOException {
		ServerSocket opened = new ServerSocket();
		opened.setReuseAddress(true);
		opened.bind(new InetSocketAddress(InetAddress.getByName("localhost"), port));
		Thread.ofPlatform().daemon().start(() -> acceptAll(opened));
		return opened;
	}
	
	private void acceptAll(ServerSocket opened) {
		try {
			while (true) {
				Socket library = opened.accept();
        Socket redis = new Socket("localhost", REDIS_PORT);
        sockets.add(library);
        sockets.add(redis);
        Thread.ofPlatform().daemon().start(() -> relay(library, redis, false));
        Thread.ofPlatform().daemon().start(() -> relay(redis, library, true));
			}
		} catch (IOException e) {
			// disconnect()가 입구를 닫으면 여기로 온다.
		}
	}
	
	private void relay(Socket from, Socket to, boolean response) {
		try (from; to) {
      InputStream input = from.getInputStream();
      OutputStream output = to.getOutputStream();
      byte[] buffer = new byte[8192];
      int length;
      while ((length = input.read(buffer)) != -1) {
        if (response) {
          Runnable beforeDrop = onNextResponse.getAndSet(null);
          if (beforeDrop != null) {
          	beforeDrop.run();
          	return;
          }
          Thread.sleep(delayMillis);
        }
        output.write(buffer, 0, length);
        output.flush();
      }
	  } catch (IOException | InterruptedException e) {
      // 어느 한쪽이 끊기면 양쪽을 모두 닫는다.
	  }
	}
	
}
