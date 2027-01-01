package io.github.seojs0823.permitkit.spring.boot;

import java.time.Duration;
import java.util.Locale;
import java.util.Objects;

import io.github.seojs0823.permitkit.RateLimitListener;
import io.github.seojs0823.permitkit.RateLimitResult;
import io.micrometer.core.instrument.MeterRegistry;

/**
 * 판정 결과를 Micrometer의 카운터로 센다.
 * 
 * <p>{@code permitkit.requests}에 정책의 이름 ({@code policy})과 결과 ({@code outcome})를
 * 태그로 붙인다.
 */
final class MicrometerRateLimitListener implements RateLimitListener {

	private static final String NAME = "permitkit.requests";
	
	private final MeterRegistry meters;
	
	MicrometerRateLimitListener(MeterRegistry meters) {
		this.meters = Objects.requireNonNull(meters, "meters");
	}

	@Override
	public void onResult(String policyName, RateLimitResult result, Duration waited) {
		String outcome = result.outcome().name().toLowerCase(Locale.ROOT);
		meters.counter(NAME, "policy", policyName, "outcome", outcome).increment();
	}
}
