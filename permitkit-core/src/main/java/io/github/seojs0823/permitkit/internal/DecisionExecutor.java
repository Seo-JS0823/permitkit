package io.github.seojs0823.permitkit.internal;

import io.github.seojs0823.permitkit.internal.algorithm.Judgment;

/**
 * 키 하나에 대한 판정을 실행한다.
 * 
 * <p>상태를 메모리에 두는 {@link MemoryExecutor}와 저장소에 두는 {@link StoreExecutor}를
 * {@link DefaultRateLimiter}가 구분하지 않고 쓰게 한다. 구현체는 여러 스레드가 동시에
 * 호출해도 안전해야 한다.
 */
@FunctionalInterface
interface DecisionExecutor {

	Judgment execute(String key);
}
