package io.github.seojs0823.permitkit.spring.internal;

import java.time.Duration;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * {@code "1m"}처럼 숫자와 단위로 적은 기간을 {@link Duration}으로 바꾼다.
 */
final class PeriodParser {

	private static final Pattern FORMAT = Pattern.compile("(\\d{1,9})(ms|s|m|h|d)");
	
	private PeriodParser() {}
	
	/**
	 * @throws IllegalArgumentException 형식이 맞지 않는 경우
	 */
	static Duration parse(String text) {
		Matcher matcher = FORMAT.matcher(text);
		
		if (!matcher.matches()) {
			throw new IllegalArgumentException("duration must be a number and a unit (ms, s, m, h, d): " + text);
		}
		
		long amount = Long.parseLong(matcher.group(1));
		String unit = matcher.group(2);
		return switch (unit) {
				case "ms" -> Duration.ofMillis(amount);
				case "s" -> Duration.ofSeconds(amount);
				case "m" -> Duration.ofMinutes(amount);
				case "h" -> Duration.ofHours(amount);
				case "d" -> Duration.ofDays(amount);
				default -> throw new IllegalArgumentException("unknown unit: " + unit);
		};
	}
}
