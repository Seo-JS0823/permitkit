package io.github.seojs0823.permitkit;

import java.util.List;
import java.util.Objects;

/**
 * 이름으로 식별하며 함께 적용되는 하나 이상의 {@link Limit} 묶음.
 *
 * <p>"1초에 10번이면서 하루에 1,000번"처럼 여러 한도를 동시에 지켜야 하는 규칙을
 * 표현한다. 모든 한도가 허용해야 요청이 허용되며, 하나라도 거부하면 나머지 한도의
 * 사용량도 차감하지 않는다.
 *
 * <p>불변 객체이므로 여러 스레드가 공유해도 안전하다. 전달받은 목록은 복사하여
 * 보관하므로 이후에 원본을 변경해도 정책에 영향을 주지 않는다. 한도의 순서는 판정
 * 결과에 영향을 주지 않지만, {@code equals}는 순서까지 비교한다.
 *
 * @param name   정책을 식별하는 이름. {@link RateLimiters}에 등록하고 조회할 때 사용한다
 * @param limits 모두 지켜야 하는 한도 목록. 변경할 수 없다
 * @see RateLimiters.Builder#policy(RateLimitPolicy)
 */
public record RateLimitPolicy(String name, List<Limit> limits) {

	/**
	 * 이름과 한도 목록을 검증하고 정책을 생성한다.
	 *
	 * @throws NullPointerException     {@code name}, {@code limits} 또는 {@code limits}의
	 *                                  원소가 {@code null}인 경우
	 * @throws IllegalArgumentException {@code name}이 공백이거나 {@code limits}가 비어 있는 경우
	 */
	public RateLimitPolicy {
		Objects.requireNonNull(name, "name");
		Objects.requireNonNull(limits, "limits");
		if (name.isBlank()) {
			throw new IllegalArgumentException("name must not be blank");
		}
		limits = List.copyOf(limits);
		if (limits.isEmpty()) {
			throw new IllegalArgumentException("limits must not be empty: " + name);
		}
	}
	
	/**
	 * 한도를 나열하여 정책을 생성한다.
	 *
	 * <pre>{@code
	 * RateLimitPolicy.of("search",
	 *         Limit.tokenBucket(10, Duration.ofSeconds(1)),
	 *         Limit.fixedWindow(1_000, Duration.ofDays(1)));
	 * }</pre>
	 *
	 * @param name   정책을 식별하는 이름
	 * @param limits 모두 지켜야 하는 하나 이상의 한도
	 * @return 새로운 정책
	 * @throws NullPointerException     {@code name}, {@code limits} 또는 {@code limits}의
	 *                                  원소가 {@code null}인 경우
	 * @throws IllegalArgumentException {@code name}이 공백이거나 {@code limits}가 비어 있는 경우
	 */
	public static RateLimitPolicy of(String name, Limit... limits) {
		Objects.requireNonNull(limits, "limits");
		return new RateLimitPolicy(name, List.of(limits));
	}
}
