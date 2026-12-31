package io.github.seojs0823.permitkit.internal.algorithm;

import java.util.List;
import java.util.Objects;

/**
 * {@link CompositeAlgorithm}을 구성하는 알고리즘들의 상태를 묶은 불변 상태.
 *
 * @param states 알고리즘과 같은 순서로 담은 상태 목록
 */
public record CompositeState(List<Object> states) {

	public CompositeState {
		Objects.requireNonNull(states, "states");
		states = List.copyOf(states);
	}
}
