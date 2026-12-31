package io.github.seojs0823.permitkit.internal.algorithm;

import java.time.Duration;
import java.time.Instant;
import java.util.Objects;

/**
 * {@link FixedWindow}의 불변 상태.
 *
 * @param windowStart 윈도우가 시작된 시각
 * @param used        이 윈도우에서 허용한 횟수
 */
public record FixedWindowState(Instant windowStart, long used) {

	public FixedWindowState {
		Objects.requireNonNull(windowStart, "windowStart");
	}
	
	public static FixedWindowState startingAt(Instant now) {
		return new FixedWindowState(now, 0);
	}
	
	public FixedWindowState useOne() {
		return new FixedWindowState(windowStart, used + 1);
	}
	
	public Instant windowEnd(Duration period) {
		Objects.requireNonNull(period, "period");
		return windowStart.plus(period);
	}
	
	/**
	 * 윈도우가 끝났는지 확인한다. 끝나는 시각은 윈도우에 포함하지 않는다.
	 *
	 * @param period 윈도우의 길이
	 * @param now    현재 시각
	 * @return 끝나는 시각과 같거나 그 이후이면 {@code true}
	 */
	public boolean isExpired(Duration period, Instant now) {
		Objects.requireNonNull(period, "period");
		Objects.requireNonNull(now, "now");
		return !now.isBefore(windowEnd(period));
	}
}
