package io.github.seojs0823.permitkit.internal;

import java.util.List;

import io.github.seojs0823.permitkit.Limit;
import io.github.seojs0823.permitkit.RateLimitStore;
import io.github.seojs0823.permitkit.internal.algorithm.Judgment;

/**
 * 읽기, 판정, 저장을 스스로 한 번에 실행하는 저장소.
 * 
 * <p>모듈끼리 쓰는 내부 규약이며 호환성을 보장하지 않는다. 직접 만든 저장소는
 * {@link RateLimitStore}만 구현하면 된다.
 */
public interface DecidingStore extends RateLimitStore {

	/**
	 * 모든 한도를 판정하고, 모두 허용할 때만 함께 소비한다.
	 * 
	 * @param key 상태를 식별하는 저장소의 키
	 * @param limits 함께 적용할 한도
	 * @return 판정 결과
	 */
	Judgment decide(String key, List<Limit> limits);
}
