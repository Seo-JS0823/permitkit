package io.github.seojs0823.permitkit.internal.algorithm;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * 여러 알고리즘을 하나처럼 다루는 컴포지트 {@link Algorithm}.
 *
 * <p>모두 허용할 때만 허용한다. 하나라도 거부하면 먼저 허용한 알고리즘의 사용량까지
 * 포함하여 아무것도 차감하지 않는다. 전체 상태를 {@link CompositeState} 하나로 묶어
 * 저장하므로, 여러 한도의 갱신도 한 번의 원자적 교체로 끝난다.
 */
public final class CompositeAlgorithm implements Algorithm<CompositeState> {

	private final List<Algorithm<Object>> algorithms;
	
	public CompositeAlgorithm(List<Algorithm<?>> algorithms) {
		Objects.requireNonNull(algorithms, "algorithms");
		if (algorithms.isEmpty()) {
			throw new IllegalArgumentException("algorithms must not be empty");
		}
		
		List<Algorithm<Object>> copied = new ArrayList<>();
		for (Algorithm<?> algorithm : algorithms) {
			copied.add(withObjectState(algorithm));
		}
		this.algorithms = List.copyOf(copied);
	}
	
	/**
	 * 상태 타입이 서로 다른 알고리즘을 한 목록에 담기 위해 {@code Object}로 변환한다.
	 *
	 * <p>i번째 알고리즘에는 항상 자신이 만든 i번째 상태만 전달하므로 안전하다.
	 */
	@SuppressWarnings("unchecked")
	private static Algorithm<Object> withObjectState(Algorithm<?> algorithm) {
		return (Algorithm<Object>) algorithm;
	}
	
	@Override
	public CompositeState initialState(Instant now) {
		Objects.requireNonNull(now, "now");
		List<Object> states = new ArrayList<>();
		for (Algorithm<Object> algorithm : algorithms) {
			states.add(algorithm.initialState(now));
		}
		return new CompositeState(states);
	}

	/**
	 * {@inheritDoc}
	 *
	 * <p>여러 알고리즘이 거부하면 가장 긴 대기 시간을 반환한다. 그보다 일찍 시도하면 남은
	 * 한도에서 다시 거부되기 때문이다.
	 */
	@Override
	public Decision<CompositeState> decide(CompositeState current, Instant now) {
		Objects.requireNonNull(current, "current");
		Objects.requireNonNull(now, "now");
		
		List<Object> nextStates = new ArrayList<>();
		boolean allAllowed = true;
		Duration longestWait = Duration.ZERO;
		
		for (int i = 0; i < algorithms.size(); i++) {
			Decision<Object> decision = algorithms.get(i).decide(current.states().get(i), now);
			nextStates.add(decision.nextState());
			
			if (!decision.allowed()) {
				allAllowed = false;
				
				if (decision.retryAfter().compareTo(longestWait) > 0) {
					longestWait = decision.retryAfter();
				}
			}
		}
		
		// nextStates에는 허용한 알고리즘이 차감한 상태가 섞여 있으므로 버린다.
		if (!allAllowed) {
			return Decision.reject(current, longestWait);
		}
		
		return Decision.allow(new CompositeState(nextStates));
	}

	/**
	 * {@inheritDoc}
	 *
	 * <p>상태를 묶어서 한꺼번에 삭제하므로, 가장 늦은 만료 시각을 따른다.
	 */
	@Override
	public Instant expiresAt(CompositeState state) {
		Objects.requireNonNull(state, "state");
		Instant latest = Instant.MIN;
		for (int i = 0; i < algorithms.size(); i++) {
			Instant expiresAt = algorithms.get(i).expiresAt(state.states().get(i));
			if (expiresAt.isAfter(latest)) {
				latest = expiresAt;
			}
		}
		return latest;
	}

}
