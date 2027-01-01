package io.github.seojs0823.permitkit;

import java.time.Duration;
import java.util.Objects;

/**
 * 일정 기간에 허용할 요청 수와 이를 적용할 알고리즘을 정의하는 불변 값 객체.
 *
 * <p>같은 허용량과 기간이라도 알고리즘에 따라 요청이 몰릴 때의 동작이 다르다.
 * 생성자 대신 알고리즘별 정적 팩토리 메서드로 생성하며, 알고리즘의 특성은
 * 각 팩토리 메서드와 {@link RateLimitType}에서 설명한다.
 *
 * <p>한도의 정의만 담고 사용량은 보관하지 않는다. 따라서 하나의 인스턴스를 여러
 * {@link RateLimitPolicy}에서 사용해도 사용량이 합산되지 않으며, 여러 스레드가
 * 공유해도 안전하다.
 *
 * <p>종류, 허용량, 기간, 버킷의 크기가 모두 같으면 동등하다. 기간은 길이로 비교하므로 60초와
 * 1분은 같은 기간이다.
 *
 * @see RateLimitPolicy
 */
public final class Limit {

	private final RateLimitType type;
	private final long permits;
	private final Duration period;
	private final long burst;
	
	/**
	 * 토큰 버킷의 최대 허용량이자 버킷의 최대 크기. 토큰을 보충하는 계산이 숫자 범위를 넘지 않게 한다.
	 */
	private static final long MAX_TOKEN_BUCKET_PERMITS = 1_000_000_000L;
	
	private Limit(RateLimitType type, long permits, Duration period, long burst) {
		Objects.requireNonNull(type, "type");
		
		if (permits <= 0) {
			throw new IllegalArgumentException("permits must be positive: " + permits);
		}
		Objects.requireNonNull(period, "period");
		
		if (period.isZero() || period.isNegative()) {
			throw new IllegalArgumentException("period must be positive: " + period);
		}
		
		if (burst <= 0) {
			throw new IllegalArgumentException("burst must be positive: " + burst);
		}
		
		this.type = type;
		this.permits = permits;
		this.period = period;
		this.burst = burst;
	}
	
	/**
	 * 고정 윈도우 방식의 한도를 생성한다.
	 *
	 * <p>윈도우는 정각 같은 달력상의 시각이 아니라 키의 첫 요청 시각에 시작하며, 끝난
	 * 뒤에는 다음 요청이 새 윈도우를 시작한다. 키마다 시작 시각과 횟수만 보관하므로
	 * 가볍지만, 윈도우의 경계 전후로 요청이 몰리면 짧은 시간에 {@code permits}의 두 배
	 * 가까이 허용될 수 있다.
	 *
	 * @param permits 윈도우 하나에서 허용할 최대 요청 수
	 * @param period  윈도우의 길이
	 * @return 고정 윈도우 방식의 한도
	 * @throws NullPointerException     {@code period}가 {@code null}인 경우
	 * @throws IllegalArgumentException {@code permits} 또는 {@code period}가 0 이하인 경우
	 */
	public static Limit fixedWindow(long permits, Duration period) {
		return new Limit(RateLimitType.FIXED_WINDOW, permits, period, permits);
	}
	
	/**
	 * 토큰 버킷 방식의 한도를 생성한다.
	 *
	 * <p>버킷은 {@code permits}개의 토큰이 가득 찬 상태로 시작하고, {@code period}마다
	 * {@code permits}개가 채워지는 속도로 토큰이 하나씩 보충된다. 모아 둔 토큰만큼은
	 * 한꺼번에 허용하므로, 평균 속도를 제한하면서 순간적인 몰림을 받아들일 때 적합하다.
	 *
	 * @param permits 버킷의 최대 토큰 수이자 {@code period} 동안 보충되는 토큰 수
	 * @param period  빈 버킷이 가득 차는 데 걸리는 시간
	 * @return 토큰 버킷 방식의 한도
	 * @throws NullPointerException     {@code period}가 {@code null}인 경우
	 * @throws IllegalArgumentException {@code permits} 또는 {@code period}가 0 이하이거나,
	 *                                  {@code permits}가 1,000,000,000을 초과하는 경우
	 */
	public static Limit tokenBucket(long permits, Duration period) {
		return tokenBucket(permits, period, permits);
	}
	
	/**
	 * 버킷의 크기를 따로 정한 토큰 버킷 방식의 한도를 생성한다.
	 * 
	 * <p>{@code period}마다 {@code permits}개가 채워지는 속도는 같고, 한꺼번에 허용하는 수만
	 * {@code burst}로 정한다. 평균 속도는 그대로 두고 순간적인 몰림을 줄이거나 늘릴 때 쓴다.
	 * 
	 * @param permits {@code period} 동안 보충되는 토큰 수
	 * @param period 토큰 {@code permits}개를 보충하는 데 걸리는 시간
	 * @param burst 버킷의 최대 토큰 수. 가득 찬 상태로 시작한다
	 * @return 토큰 버킷 방식의 한도
	 * @throws NullPointerException {@code period}가 {@code null}인 경우
	 * @throws IllegalArgumentException 0 이하인 값이 있거나, {@code permits} 또는
	 *                                  {@code burst}가 1,000,000,000을 초과하는 경우
	 */
	public static Limit tokenBucket(long permits, Duration period, long burst) {
		if (permits > MAX_TOKEN_BUCKET_PERMITS) {
			throw new IllegalArgumentException("permits must be at most " + MAX_TOKEN_BUCKET_PERMITS
					+ " for token bucket: " + permits);
		}
		if (burst > MAX_TOKEN_BUCKET_PERMITS) {
			throw new IllegalArgumentException(
					"busrt must be at most " + MAX_TOKEN_BUCKET_PERMITS + ": " + burst);
		}
		return new Limit(RateLimitType.TOKEN_BUCKET, permits, period, burst);
	}
	
	/**
	 * 슬라이딩 윈도우 로그 방식의 한도를 생성한다.
	 *
	 * <p>요청 시각을 기준으로 직전 {@code period} 동안 허용한 횟수를 센다. 고정 윈도우와
	 * 달리 경계에서 한도를 초과하지 않는다. 대신 키마다 최대 {@code permits}개의 허용
	 * 시각을 보관하므로, 허용량이 크면 메모리 사용량과 판정 비용이 함께 늘어난다.
	 *
	 * @param permits 직전 {@code period} 동안 허용할 최대 요청 수
	 * @param period  되돌아볼 기간
	 * @return 슬라이딩 윈도우 로그 방식의 한도
	 * @throws NullPointerException     {@code period}가 {@code null}인 경우
	 * @throws IllegalArgumentException {@code permits} 또는 {@code period}가 0 이하인 경우
	 */
	public static Limit slidingWindowLog(long permits, Duration period) {
		return new Limit(RateLimitType.SLIDING_WINDOW_LOG, permits, period, permits);
	}
	
	/**
	 * 리키 버킷 방식의 한도를 생성한다.
	 *
	 * <p>요청을 {@code period / permits} 간격으로 하나씩만 허용한다. 오래 쉬었더라도
	 * 한꺼번에 허용하지 않으므로, 호출 간격을 일정하게 유지해야 할 때 적합하다. 간격보다
	 * 일찍 도착한 요청은 대기열에 쌓지 않고 거부한다.
	 *
	 * <p>간격이 나누어떨어지지 않으면 나노초 단위로 올림하여 한도를 넘지 않게 한다.
	 *
	 * @param permits {@code period} 동안 허용할 요청 수
	 * @param period  {@code permits}개의 요청을 고르게 나눌 기간
	 * @return 리키 버킷 방식의 한도
	 * @throws NullPointerException     {@code period}가 {@code null}인 경우
	 * @throws IllegalArgumentException {@code permits} 또는 {@code period}가 0 이하인 경우
	 */
	public static Limit leakyBucket(long permits, Duration period) {
		return new Limit(RateLimitType.LEAKY_BUCKET, permits, period, permits);
	}
	
	public RateLimitType type() {
		return type;
	}
	
	/**
	 * 허용량을 반환한다. 정확한 의미는 {@link #type()}에 따라 다르며, 각 팩토리 메서드의
	 * 설명을 따른다.
	 *
	 * @return 1 이상의 허용량
	 */
	public long permits() {
		return permits;
	}
	
	/**
	 * 허용량이 적용되는 기간을 반환한다.
	 *
	 * @return 0보다 긴 기간
	 */
	public Duration period() {
		return period;
	}
	
	/**
	 * 버킷의 크기를 반환한다. 토큰 버킷이 아니면 {@link #permits()}와 같다.
	 * 
	 * @return 1 이상의 버킷 크기
	 */
	public long burst() {
		return burst;
	}
	
	@Override
	public boolean equals(Object other) {
		if (this == other) return true;
		if(!(other instanceof Limit that)) return false;
		return type == that.type
				&& permits == that.permits
				&& period.equals(that.period)
				&& burst == that.burst;
	}
	
	@Override
	public int hashCode() {
		return Objects.hash(type, permits, period, burst);
	}
}
