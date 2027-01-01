package io.github.seojs0823.permitkit.spring.boot;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * {@code permitkit}으로 시작하는 설정값.
 * 
 * @param store 사용할 저장소. 적지 않으면 {@code null}이며 자동으로 고른다.
 * @param keyPrefix 저장 키의 맨 앞에 붙일 접두사
 */
@ConfigurationProperties("permitkit")
record PermitKitProperties(StoreType store, @DefaultValue("permitkit") String keyPrefix) {

	/**
	 * 설정으로 고를 수 있는 저장소의 종류
	 * {@code "memory"}, {@code "redis"}
	 */
	enum StoreType {
		MEMORY,
		
		REDIS
	}
}
