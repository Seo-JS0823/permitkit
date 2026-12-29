package io.github.seojs0823.permitkit.internal;

import java.time.Duration;

/**
 * 현재 스레드를 대기시키는 방법을 추상화한 전략 인터페이스.
 *
 * <p>실행할 때는 {@link Thread#sleep(Duration)}을 사용하고, 테스트에서는 실제로 기다리지
 * 않는 구현으로 교체한다.
 */
@FunctionalInterface
public interface Sleeper {

	void sleep(Duration duration) throws InterruptedException;
}
