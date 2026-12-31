package io.github.seojs0823.permitkit.internal.algorithm;

import java.time.Duration;

/**
 * 판정을 어디에서 실행했는지와 관계없이 공통으로 얻는 결과.
 */
public interface Judgment {

	boolean allowed();
	
	/** 다시 시도할 수 있을 때까지 남은 시간. 허용했으면 0이다. */
	Duration retryAfter();
}
