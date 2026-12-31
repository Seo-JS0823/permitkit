package io.github.seojs0823.permitkit.internal.codec;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

import io.github.seojs0823.permitkit.Limit;
import io.github.seojs0823.permitkit.internal.algorithm.AlgorithmFactory;
import io.github.seojs0823.permitkit.internal.algorithm.CompositeState;

/**
 * 한도에 맞는 {@link StateCodec}을 만드는 팩토리.
 * 
 * <p>{@code AlgorithmFactory}와 짝을 이룬다.
 * 같은 한도로 만든 알고리즘과 코덱은 같은 타입의 상태를 다룬다.
 */
public final class StateCodecFactory {

	private StateCodecFactory() {}
	
	static StateCodec<?> create(Limit limit) {
		Objects.requireNonNull(limit, "limit");
		
		return switch (limit.type()) {
			case FIXED_WINDOW -> new FixedWindowCodec();
			case TOKEN_BUCKET -> new TokenBucketCodec();
			case SLIDING_WINDOW_LOG -> new SlidingWindowLogCodec();
			case LEAKY_BUCKET -> new LeakyBucketCodec();
		};
	}
	
	/**
	 * {@code AlgorithmFactory#createAll}이 만든 알고리즘의 상태를
	 * 변환하는 코덱을 만든다.
	 */
	public static StateCodec<CompositeState> createAll(List<Limit> limits) {
		Objects.requireNonNull(limits, "limits");
		List<StateCodec<?>> codecs = new ArrayList<>();
		for (Limit limit : limits) {
			codecs.add(create(limit));
		}
		return new CompositeCodec(codecs);
	}
}
