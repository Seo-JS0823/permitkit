package io.github.seojs0823.permitkit;

/**
 * {@link Limit}을 적용하는 알고리즘의 종류.
 *
 * <p>알고리즘은 요청이 몰릴 때의 동작과 키마다 보관하는 상태의 크기가 서로 다르다.
 *
 * @see Limit
 */
public enum RateLimitType {

	/**
	 * 첫 요청부터 시작하는 고정된 길이의 윈도우마다 허용 횟수를 센다.
	 *
	 * <p>상태가 작고 단순하지만, 윈도우의 경계 전후로 요청이 몰리면 허용량을 초과할 수
	 * 있다.
	 *
	 * @see Limit#fixedWindow
	 */
	FIXED_WINDOW,
	
	/**
	 * 일정한 속도로 보충되는 토큰을 요청마다 하나씩 소비한다.
	 *
	 * <p>평균 속도를 제한하면서, 쌓인 토큰만큼은 순간적인 몰림을 허용한다.
	 *
	 * @see Limit#tokenBucket
	 */
	TOKEN_BUCKET,
	
	/**
	 * 허용한 시각을 모두 기록하고, 요청 시점에서 직전 기간의 횟수를 센다.
	 *
	 * <p>경계에서도 허용량을 정확히 지키지만, 보관하는 상태가 허용량에 비례하여 커진다.
	 *
	 * @see Limit#slidingWindowLog
	 */
	SLIDING_WINDOW_LOG,
	
	/**
	 * 요청을 일정한 간격으로 하나씩만 허용한다.
	 *
	 * <p>몰림을 전혀 허용하지 않으며, 간격보다 일찍 도착한 요청은 거부한다.
	 *
	 * @see Limit#leakyBucket
	 */
	LEAKY_BUCKET
}
