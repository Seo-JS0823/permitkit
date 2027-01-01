package io.github.seojs0823.permitkit.spring.boot;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * {@code permitkit}으로 시작하는 설정값.
 * 
 * @param store 사용할 저장소. 적지 않으면 {@code null}이며 자동으로 고른다.
 */
@ConfigurationProperties("permitkit")
public record PermitKitProperties(StoreType store) {

	/**
	 * 설정으로 고를 수 있는 저장소의 종류
	 * {@code "memory"}, {@code "redis"}
	 */
	enum StoreType {
		MEMORY,
		
		REDIS
	}
}
