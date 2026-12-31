package io.github.seojs0823.permitkit.internal.algorithm;

import java.time.Duration;
import java.util.Objects;

/**
 * {@link Algorithm}이 계산한 판정과 다음 상태.
 *
 * <p>사용자에게 공개하는 {@code RateLimitResult}와 달리 내부 상태를 포함한다.
 *
 * @param <S>        알고리즘이 사용하는 상태의 타입
 * @param allowed    요청을 허용하면 {@code true}
 * @param nextState  판정 이후의 상태. 허용한 경우에만 저장한다
 * @param retryAfter 다시 시도할 수 있을 때까지 남은 시간. 허용한 경우 0이다
 */
public record Decision<S>(boolean allowed, S nextState, Duration retryAfter) implements Judgment {
	
	public Decision {
		Objects.requireNonNull(nextState, "nextState");
		Objects.requireNonNull(retryAfter, "retryAfter");
	}
	
	public static <S> Decision<S> allow(S nextState) {
		return new Decision<>(true, nextState, Duration.ZERO);
	}
	
	/**
	 * 거부 판정을 생성한다.
	 *
	 * @param currentState 이번 요청의 사용량을 더하지 않은 상태
	 * @param retryAfter   다시 시도할 수 있을 때까지 남은 시간
	 * @return 거부 판정
	 */
	public static <S> Decision<S> reject(S currentState, Duration retryAfter) {
		return new Decision<>(false, currentState, retryAfter);
	}
}
