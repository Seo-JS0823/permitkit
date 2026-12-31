package io.github.seojs0823.permitkit.spring.internal;

import java.time.Duration;

import org.springframework.core.annotation.Order;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

import io.github.seojs0823.permitkit.spring.RateLimitExceededException;
import io.github.seojs0823.permitkit.spring.RateLimitStoreException;

/**
 * 한도 때문에 실행하지 못한 요청을 HTTP 응답으로 바꾼다.
 * 
 * <p>응답을 바꾸려면 더 앞선 순서를 지정한 처리기를 등록한다.
 */
@RestControllerAdvice
@Order(0)
public final class RateLimitExceptionHandler {

	@ExceptionHandler
	ResponseEntity<Void> handleExceeded(RateLimitExceededException e) {
		return ResponseEntity.status(HttpStatus.TOO_MANY_REQUESTS)
				.header(HttpHeaders.RETRY_AFTER, String.valueOf(toSecondsRoundedUp(e.retryAfter())))
				.build();
	}
	
	@ExceptionHandler
	ResponseEntity<Void> handleStoreFailure(RateLimitStoreException e) {
		return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
				.build();
	}
	
	/** 초 단위로 올림한다. 버리면 아직 허용되지 않는 때에 다시 오게 된다. */
	static long toSecondsRoundedUp(Duration duration) {
		long seconds = duration.toSeconds();
		if (duration.getNano() > 0) {
			seconds++;
		}
		return seconds;
	}
}
