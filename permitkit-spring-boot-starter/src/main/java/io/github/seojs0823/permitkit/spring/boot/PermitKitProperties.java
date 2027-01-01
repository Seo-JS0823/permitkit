package io.github.seojs0823.permitkit.spring.boot;

import java.time.Duration;
import java.util.List;
import java.util.Map;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

import io.github.seojs0823.permitkit.OnStoreFailure;
import io.github.seojs0823.permitkit.RateLimitType;

/**
 * {@code permitkit}으로 시작하는 설정값.
 * 
 * @param store 사용할 저장소. 적지 않으면 {@code null}이며 자동으로 고른다.
 * @param keyPrefix 저장 키의 맨 앞에 붙일 접두사
 * @param storeTimeout 저장소를 쓰는 판정 하나를 기다릴 최대 시간
 * @param maxInFlight 저장소를 쓰는 판정을 동시에 진행할 최대 개수
 * @param onStoreFailure 저장소 장애로 판정하지 못했을 때 요청을 처리하는 방법
 * @param policies 이름마다 적은 정책. 적지 않으면 비어 있다
 */
@ConfigurationProperties("permitkit")
record PermitKitProperties(
		StoreType store,
		@DefaultValue("permitkit") String keyPrefix,
		@DefaultValue("100ms") Duration storeTimeout,
		@DefaultValue("256") int maxInFlight,
		@DefaultValue("deny") OnStoreFailure onStoreFailure,
		@DefaultValue Map<String, PolicyProperties> policies) {

	/**
	 * 정책 하나의 설정값.
	 * 
	 * @param type 한도를 적용할 알고리즘
	 * @param permits 허용할 요청 수
	 * @param period 허용량을 적용할 기간. 적지 않으면 {@code null}이다.
	 * @param burst 토큰 버킷의 크기. 적지 않으면 0이며 허용량과 같다.
	 * @param onStoreFailure 이 정책에만 적용할 저장소 장애 처리 방법. 적지 않으면
	 *                       {@code null}이며 전체 설정을 따른다.
	 * @param limits 함께 적용할 한도 목록. 적지 않으면 비어 있다.
	 */
	record PolicyProperties(
			@DefaultValue("token-bucket") RateLimitType type,
			long permits,
			Duration period,
			long burst,
			OnStoreFailure onStoreFailure,
			@DefaultValue List<LimitProperties> limits) {
	}
	
	/**
	 * 한도 하나의 설정값.
	 * 
	 * @param type 한도를 적용할 알고리즘
	 * @param permits 허용할 요청 수
	 * @param period 허용량을 적용할 기간. 적지 않으면 {@code null}이다.
	 * @param burst 토큰 버킷의 크기. 적지 않으면 0이며 허용량과 같다.
	 */
	record LimitProperties(
			@DefaultValue("token-bucket") RateLimitType type,
			long permits,
			Duration period,
			long burst) {
	}
	
	/**
	 * 설정으로 고를 수 있는 저장소의 종류
	 * {@code "memory"}, {@code "redis"}
	 */
	enum StoreType {
		MEMORY,
		
		REDIS
	}
}
