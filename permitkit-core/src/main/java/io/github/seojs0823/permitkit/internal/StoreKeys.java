package io.github.seojs0823.permitkit.internal;

import java.util.Objects;
import java.util.stream.Collectors;

import io.github.seojs0823.permitkit.Limit;
import io.github.seojs0823.permitkit.RateLimitPolicy;

/**
 * 정책 하나의 요청 키를 저장소의 키로 바꾼다.
 * 
 * <p>저장소의 여러 정책과 다른 프로그램이 함께 쓸 수 있다. 정책이 다르면 저장소의 키도
 * 항상 다르도록 다음 형식을 쓴다.
 * 
 * <pre>
 * permitkit:이름의 길이:이름:한도:요청 키
 * permitkit:4:post:FIXED_WINDOW-100-PT1M:userA
 * </pre>
 * 
 * <p>이름 앞에 길이를 적으므로 이름이나 요청 키에 {@code :}이 있어도 겹치지 않는다.
 * 알고리즘과 기간을 포함하므로 이것이나 그 순서를
 * 바꾸면 새 키를 쓰며, 이전 상태는 이어받지 않는다.
 */
final class StoreKeys {
	
	private final String prefix;
	
	/**
	 * @param keyPrefix 모든 키의 맨 앞에 붙일 접두사
	 * @param policy 키를 만들 정책
	 */
	StoreKeys(String keyPrefix, RateLimitPolicy policy) {
		Objects.requireNonNull(keyPrefix, "keyPrefix");
		Objects.requireNonNull(policy, "policy");
		String name = policy.name();
		String limits = policy.limits().stream()
				.map(StoreKeys::describe)
				.collect(Collectors.joining(","));
		
		this.prefix = keyPrefix + ":" + name.length() + ":" + name + ":" + limits + ":";
	}
	
	/**
	 * @param key 요청 키. 키 없는 요청이면 빈 문자열
	 * @return 저장소에서 쓸 키
	 */
	String of(String key) {
		return prefix + key;
	}
	
	private static String describe(Limit limit) {
		return limit.type() + "-" + limit.period();
	}
}
