package io.github.seojs0823.permitkit.internal;

import java.time.Duration;
import java.util.Objects;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.FutureTask;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.function.Supplier;

/**
 * 저장소를 쓰는 작업을 기다리는 시간과 동시에 진행하는 수를 제한한다.
 * 
 * <p>작업은 별도의 가상 스레드에서 실행하고, 호출한 스레드는 제한 시간까지만 기다린다.
 * 저장소 자체에 시간 제한이 없어도 요청을 처리하는 스레드가 오래 붙잡히지 않는다.
 * 
 * <p>기다리기를 그만두어도 작업이 바로 끝나는 것은 아니다. 끝나지 않은 작업이 한없이
 * 쌓이지 않도록, 상한에 이르면 새 작업을 시작하지 않는다.
 * 
 * <p>여러 스레드가 공유할 수 있다.
 */
public final class StoreCallLimiter {

	private final Duration timeout;
	private final Semaphore inFlight;
	
	/**
	 * @param timeout 작업 하나를 기다릴 최대 시간
	 * @param maxInFlight 동시에 진행할 수 있는 작업의 최대 개수
	 * @throws NullPointerException {@code timeout}이 {@code null}인 경우
	 * @throws IllegalArgumentException 인자가 0 이하인 경우
	 */
	public StoreCallLimiter(Duration timeout, int maxInFlight) {
		Objects.requireNonNull(timeout, "timeout");
		if (!timeout.isPositive()) {
			throw new IllegalArgumentException("timeout must be positive: " + timeout);
		}
		
		if (maxInFlight <= 0) {
			throw new IllegalArgumentException("maxInFlight must be positive: " + maxInFlight);
		}
		
		this.timeout = timeout;
		this.inFlight = new Semaphore(maxInFlight);
	}
	
	/**
	 * 작업을 실행하고 제한 시간 안에 결과를 받는다.
	 * 
	 * <p>작업이 던진 비검사 예외는 그대로 전달한다.
	 * 
	 * @throws StoreFailureException 상한에 이르렀거나, 제한 시간이 지났거나, 기다리는 동안
	 *                               인터럽트된 경우
	 */
	<T> T call(Supplier<T> action) {
		return call(action, timeout);
	}
	
	/**
	 * {@link #call(Supplier)}와 같지만, {@code maxTime}이 더 짧으면 그만큼만 기다린다.
	 * 
	 * @throws WaitExpiredException 저장소의 제한 시간보다 {@code maxTime}이 먼저 끝난 경우
	 */
	<T> T call(Supplier<T> action, Duration maxTime) {
		Objects.requireNonNull(action, "action");
		if (!maxTime.isPositive()) {
			throw new WaitExpiredException("no time left to call store");
		}
		
		if (!inFlight.tryAcquire()) {
			throw new StoreFailureException("too many store calls in flight");
		}
		
		FutureTask<T> task = new FutureTask<>(action::get);
		Thread.ofVirtual().name("permitkit-store").start(() -> {
			try {
				task.run();
			} finally {
				inFlight.release();
			}
		});
		return await(task, maxTime);
	}
	
	private <T> T await(FutureTask<T> task, Duration maxTime) {
		boolean shortened = maxTime.compareTo(timeout) < 0;
		Duration limit = shortened ? maxTime : timeout;
		try {
			return task.get(limit.toNanos(), TimeUnit.NANOSECONDS);
		} catch (InterruptedException e) {
			task.cancel(false);
			// 인터럽트를 삼키지 않고, 호출한 쪽이 알 수 있게 되돌려 놓는다.
			Thread.currentThread().interrupt();
			throw new StoreFailureException("interrupted while waiting for store", e);
		} catch (TimeoutException e) {
			task.cancel(false);
			if (shortened) {
				throw new WaitExpiredException("wait expired before store responded");
			}
			throw new StoreFailureException("store did not respond within " + timeout, e);				
		} catch (ExecutionException e) {
			// 가상 스레드에서 난 예외는 포장되어 오므로 원래 예외를 꺼낸다.
			if (e.getCause() instanceof RuntimeException cause) {
				throw cause;
			}
			throw new StoreFailureException("store call failed", e.getCause());
		}
	}
}
