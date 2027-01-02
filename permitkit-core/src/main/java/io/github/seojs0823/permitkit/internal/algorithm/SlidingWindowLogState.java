package io.github.seojs0823.permitkit.internal.algorithm;

import java.time.Instant;
import java.util.Collections;
import java.util.List;
import java.util.Objects;

/**
 * {@link SlidingWindowLog}의 불변 상태.
 *
 * @param allowedAt 요청을 허용한 시각 목록. 시각 순서로 정렬되어 있다고 보장하지 않는다
 */
public record SlidingWindowLogState(List<Instant> allowedAt) {

	public SlidingWindowLogState {
		Objects.requireNonNull(allowedAt, "allowedAt");
		allowedAt = List.copyOf(allowedAt);
	}
	
	public static SlidingWindowLogState empty() {
		return new SlidingWindowLogState(List.of());
	}
	
	public SlidingWindowLogState add(Instant now) {
		Objects.requireNonNull(now, "now");
		
		int count = allowedAt.size();
		Instant[] next = allowedAt.toArray(new Instant[count + 1]);
		next[count] = now;
		
		return new SlidingWindowLogState(List.of(next));
	}
	
	/**
	 * 지정한 시각까지의 기록을 제외한 새 상태를 반환한다.
	 *
	 * @param boundary 제외할 마지막 시각. 이 시각과 같은 기록도 제외한다
	 * @return {@code boundary} 이후의 기록만 담은 상태
	 */
	public SlidingWindowLogState removeUntil(Instant boundary) {
		Objects.requireNonNull(boundary, "boundary");
		
		int remainingCount = 0;
		for (Instant time : allowedAt) {
			if (time.isAfter(boundary)) {
				remainingCount++;
			}
		}
		if (remainingCount == allowedAt.size()) {
			return this;
		}
		
		Instant[] remaining = new Instant[remainingCount];
		int index = 0;
		for (Instant time : allowedAt) {
			if (time.isAfter(boundary)) {
				remaining[index++] = time;
			}
		}
		return new SlidingWindowLogState(List.of(remaining));
	}
	
	public int count() {
		return allowedAt.size();
	}
	
	/**
	 * 가장 이른 허용 시각을 반환한다.
	 *
	 * <p>동시 요청에서는 늦은 시각이 먼저 기록될 수 있으므로, 첫 번째 원소를 쓰지 않고
	 * 최솟값을 찾는다.
	 *
	 * @return 가장 이른 허용 시각
	 * @throws java.util.NoSuchElementException 기록이 없는 경우
	 */
	public Instant oldest() {
		return Collections.min(allowedAt);
	}
	
	/**
	 * 가장 늦은 허용 시각을 반환한다.
	 *
	 * @return 가장 늦은 허용 시각
	 * @throws java.util.NoSuchElementException 기록이 없는 경우
	 */
	public Instant newest() {
		return Collections.max(allowedAt);
	}
}
