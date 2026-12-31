package io.github.seojs0823.permitkit.internal.algorithm;

import java.time.Instant;

/**
 * Rate Limit 판정을 계산하는 알고리즘의 전략 인터페이스.
 *
 * <p>구현체는 상태를 보관하거나 시계를 읽지 않고, 전달받은 상태와 시각만으로 결과를
 * 계산한다. 저장과 동시성 제어는 {@code MemoryExecutor}가 맡으므로, 저장에 실패하면 같은
 * 요청을 다시 계산해도 문제가 없다.
 *
 * @param <S> 알고리즘이 사용하는 상태의 타입. 불변이어야 하며 {@code equals}로 내용을
 *            비교할 수 있어야 한다
 */
public interface Algorithm<S> {

	/**
	 * 저장된 상태가 없는 키에 사용할 초기 상태를 생성한다.
	 *
	 * @param now 현재 시각
	 * @return 아직 사용량이 없는 상태
	 */
	S initialState(Instant now);
	
	/**
	 * 요청을 허용할지 판정하고 다음 상태를 계산한다. {@code current}는 변경하지 않는다.
	 *
	 * @param current 현재 상태
	 * @param now     현재 시각
	 * @return 판정과 다음 상태
	 */
	Decision<S> decide(S current, Instant now);
	
	/**
	 * 상태를 삭제해도 되는 가장 이른 시각을 계산한다.
	 *
	 * <p>이 시각부터는 초기 상태에서 다시 시작해도 판정 결과가 같아야 한다. 실제보다 이른
	 * 시각을 반환하면 사용량이 사라져 한도를 초과하게 된다.
	 *
	 * @param state 확인할 상태
	 * @return 만료 시각
	 */
	Instant expiresAt(S state);
}
