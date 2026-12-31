package io.github.seojs0823.permitkit.internal.algorithm;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

import io.github.seojs0823.permitkit.Limit;

/**
 * {@link Limit}에 맞는 {@link Algorithm}을 생성하는 팩토리.
 *
 * <p>한도의 종류와 구현 클래스의 대응을 이곳에만 두어, 나머지 코드가 구체적인 알고리즘에
 * 의존하지 않게 한다.
 */
public final class AlgorithmFactory {

	private AlgorithmFactory() {}
	
	public static Algorithm<?> create(Limit limit) {
		Objects.requireNonNull(limit, "limit");
		
		return switch (limit.type()) {
				case FIXED_WINDOW -> new FixedWindow(limit);
				case TOKEN_BUCKET -> new TokenBucket(limit);
				case SLIDING_WINDOW_LOG -> new SlidingWindowLog(limit);
				case LEAKY_BUCKET -> new LeakyBucket(limit);
		};
	}
	
	/**
	 * 모든 한도를 함께 적용하는 하나의 알고리즘을 생성한다.
	 *
	 * @param limits 하나 이상의 한도
	 * @return 한도를 전달받은 순서대로 묶은 {@link CompositeAlgorithm}
	 */
	public static Algorithm<CompositeState> createAll(List<Limit> limits) {
		Objects.requireNonNull(limits, "limits");
		List<Algorithm<?>> algorithms = new ArrayList<>();
		for (Limit limit : limits) {
			algorithms.add(create(limit));
		}
		return new CompositeAlgorithm(algorithms);
	}
}
