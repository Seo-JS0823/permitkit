package io.github.seojs0823.permitkit.internal.algorithm;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Duration;
import java.time.Instant;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import io.github.seojs0823.permitkit.Limit;

/**
 * {@link FixedWindow}의 판정과 다음 상태를 검증한다.
 *
 * <p>알고리즘이 시계를 읽지 않으므로 상태와 시각을 직접 전달하여 경계를 확인한다.
 */
class FixedWindowTest {

	private static final Instant START = Instant.parse("2026-01-01T00:00:00Z");
	
	private final FixedWindow algorithm = new FixedWindow(Limit.fixedWindow(2, Duration.ofMinutes(1)));
	
	@Test
	@DisplayName("한도 안의 요청은 허용하고 사용량을 1 늘린다")
	void allowedWithinLimit() {
		Decision<FixedWindowState> decision = algorithm.decide(algorithm.initialState(START), START);
		
		assertTrue(decision.allowed());
		assertEquals(1, decision.nextState().used());
	}
	
	@Test
	@DisplayName("한도를 넘으면 거부하고 남은 시간을 알려 준다")
	void rejectsOverLimit() {
		// 이미 2번을 모두 사용한 상태
		FixedWindowState full = new FixedWindowState(START, 2);

		// 시작한 지 20초 뒤에 또 요청한다.
		Decision<FixedWindowState> decision = algorithm.decide(full, START.plusSeconds(20));
		
		assertFalse(decision.allowed());
		// 60초중 20초가 지났으므로 40초가 남았다.
		assertEquals(Duration.ofSeconds(40), decision.retryAfter());
		// 거부된 요청은 상태를 바꾸지 않는다.
		assertEquals(full, decision.nextState());
	}
	
	@Test
	@DisplayName("윈도우가 끝나는 순간부터 새로 센다")
	void startsNewWindow() {
		FixedWindowState full = new FixedWindowState(START, 2);
		// 정확히 60초가 지난 경계 시각
		Instant end = START.plusSeconds(60);
		
		Decision<FixedWindowState> decision = algorithm.decide(full, end);
		
		assertTrue(decision.allowed());
		
		assertEquals(new FixedWindowState(end, 1), decision.nextState());
	}
}
