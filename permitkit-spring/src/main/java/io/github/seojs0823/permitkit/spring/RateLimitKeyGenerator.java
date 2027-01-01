package io.github.seojs0823.permitkit.spring;

import java.lang.reflect.Method;

/**
 * 한도를 따로 적용할 키를 코드로 구한다.
 * 
 * <p>로그인한 사용자나 IP 주소처럼 매개변수에 없는 값을 키로 쓸 때 구현해 빈으로 등록하고,
 * {@link RateLimit#keyGenerator()}에 그 빈의 이름을 적는다.
 * 
 * <p>여러 스레드가 동시에 호출한다.
 */
@FunctionalInterface
public interface RateLimitKeyGenerator {

	/**
	 * @param method 호출된 메서드
	 * @param arguments 메서드에 전달된 값
	 * @return 요청 키. {@code null}이거나 비어 있으면 메서드를 실행하지 않는다
	 */
	String generate(Method method, Object[] arguments);
}
