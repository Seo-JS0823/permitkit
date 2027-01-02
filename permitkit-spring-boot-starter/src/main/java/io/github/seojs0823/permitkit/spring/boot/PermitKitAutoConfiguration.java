package io.github.seojs0823.permitkit.spring.boot;

import java.time.Duration;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.config.BeanDefinition;
import org.springframework.beans.factory.config.ConfigurableListableBeanFactory;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBooleanProperty;
import org.springframework.boot.autoconfigure.condition.ConditionalOnClass;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.autoconfigure.condition.ConditionalOnSingleCandidate;
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication.Type;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Role;
import org.springframework.core.annotation.Order;
import org.springframework.core.env.Environment;
import org.springframework.data.redis.connection.lettuce.LettuceConnectionFactory;

import io.github.seojs0823.permitkit.Limit;
import io.github.seojs0823.permitkit.OnStoreFailure;
import io.github.seojs0823.permitkit.RateLimitListener;
import io.github.seojs0823.permitkit.RateLimitPolicy;
import io.github.seojs0823.permitkit.RateLimitStore;
import io.github.seojs0823.permitkit.RateLimitType;
import io.github.seojs0823.permitkit.RateLimiters;
import io.github.seojs0823.permitkit.redis.RedisRateLimitStore;
import io.github.seojs0823.permitkit.spring.RateLimitConfigurationException;
import io.github.seojs0823.permitkit.spring.boot.PermitKitProperties.LimitProperties;
import io.github.seojs0823.permitkit.spring.boot.PermitKitProperties.PolicyProperties;
import io.github.seojs0823.permitkit.spring.boot.PermitKitProperties.StoreType;
import io.github.seojs0823.permitkit.spring.internal.RateLimitAdvisor;
import io.github.seojs0823.permitkit.spring.internal.RateLimitExceptionHandler;
import io.github.seojs0823.permitkit.spring.internal.RateLimitPolicyFactory;
import io.github.seojs0823.permitkit.spring.internal.RateLimitRegistry;
import io.lettuce.core.AbstractRedisClient;
import io.lettuce.core.RedisClient;
import io.micrometer.core.instrument.MeterRegistry;

/**
 * 의존성만 추가해도 {@code @RateLimit}이 동작하도록 필요한 빈을 등록한다.
 * 
 * <p>{@code permitkit.enabled=false}이면 아무것도 등록하지 않는다.
 */
@AutoConfiguration(
		afterName = {
				"org.springframework.boot.data.redis.autoconfigure.DataRedisAutoConfiguration",
				"org.springframework.boot.micrometer.metrics.autoconfigure.CompositeMeterRegistryAutoConfiguration"
})
@ConditionalOnBooleanProperty(name = "permitkit.enabled", matchIfMissing = true)
@EnableConfigurationProperties({
	PermitKitProperties.class
})
public final class PermitKitAutoConfiguration {

	@Bean
	@Role(BeanDefinition.ROLE_INFRASTRUCTURE)
	static RateLimitRegistry rateLimitRegistry(ConfigurableListableBeanFactory beanFactory,
			ObjectProvider<RateLimitStore> stores, ObjectProvider<RateLimitListener> listeners,
			PermitKitProperties properties, Environment environment) {
		RateLimiters.Builder builder = RateLimiters.builder();
		builder.keyPrefix(properties.keyPrefix());
		builder.storeTimeout(properties.storeTimeout());
		builder.maxInFlight(properties.maxInFlight());
		builder.onStoreFailure(properties.onStoreFailure());
		RateLimitStore store = stores.getIfAvailable();
		if (store != null) {
			builder.store(store);
		}
		else if (properties.store() == StoreType.REDIS) {
			throw new RateLimitConfigurationException(
					"permitkit.store=redis requires the permitkit-redis module", null);
		}
		else if ("".equals(environment.getProperty("permitkit.store"))) {
			throw new RateLimitConfigurationException(
					"permitkit.store must be memory or redis", null);
		}
		
		listeners.orderedStream().forEach(listener -> {
			builder.listener(listener);
		});
		
		Map<String, RateLimitPolicy> configured = new HashMap<>();
		Map<String, OnStoreFailure> onStoreFailures = new HashMap<>();
		properties.policies().forEach((name, policy) -> {
			configured.put(name, createPolicy(name, policy));
			
			if (policy.onStoreFailure() != null) {
				onStoreFailures.put(name, policy.onStoreFailure());
			}
		});
		return new RateLimitRegistry(beanFactory, builder, configured, onStoreFailures);
	}
	
	/**
	 * 설정값을 정책으로 바꾼다. 한도를 하나만 적었으면 그 하나로 만든다.
	 */
	private static RateLimitPolicy createPolicy(String name, PolicyProperties policy) {
		String path = "permitkit.policies." + name;
		if (policy.limits().isEmpty()) {
			return RateLimitPolicy.of(name,
					createLimit(path, policy.type(), policy.permits(), policy.period(), policy.burst()));
		}
		
		if (   policy.permits() != 0
				|| policy.period() != null
				|| policy.burst() != 0) {
			throw new RateLimitConfigurationException(
					path + " must use either limits or permits and period (with burst), not both", null);
		}
		
		List<Limit> limits = new ArrayList<>();
		for (int i = 0; i < policy.limits().size(); i++) {
			LimitProperties limit = policy.limits().get(i);
			String limitPath = path + ".limits[" + i + "]";
			limits.add(createLimit(limitPath, limit.type(), limit.permits(), limit.period(), limit.burst()));
		}
		return new RateLimitPolicy(name, limits);
	}
	
	/** 설정값을 한도로 바꾼다. 잘못되었으면 어느 설정인지 알린다. */
	private static Limit createLimit(String path, RateLimitType type, long permits, Duration period, long burst) {
		if (period == null) {
			throw new RateLimitConfigurationException(path + ".period is required", null);
		}
		try {
			return RateLimitPolicyFactory.createLimit(type, permits, period, burst);
		} catch (IllegalArgumentException e) {
			throw new RateLimitConfigurationException("invalid " + path + ": " + e.getMessage(), e);
		}
	}
	
	@Bean
	@Role(BeanDefinition.ROLE_INFRASTRUCTURE)
	static RateLimitAdvisor rateLimitAdvisor(ObjectProvider<RateLimitRegistry> registry) {
		return new RateLimitAdvisor(
				() -> registry.getObject().get(),
				beanName -> registry.getObject().keyGenerator(beanName));
	}
	
	/** Spring Boot가 만들어 둔 Redis 연결이 있으면 그 설정을 그대로 사용 */
	@Configuration(proxyBeanMethods = false)
	@Order(1)
	@ConditionalOnClass({
		RedisRateLimitStore.class,
		LettuceConnectionFactory.class
	})
	@ConditionalOnMissingBean({
		RateLimitStore.class,
		RedisClient.class
	})
	@ConditionalOnSingleCandidate(LettuceConnectionFactory.class)
	@ConditionalOnProperty(name = "permitkit.store", havingValue = "redis", matchIfMissing = true)
	static class SpringDataRedisConfiguration {
		
		@Bean
		RestartableRedisStore springDataRedisRateLimitStore(LettuceConnectionFactory factory) {
			return new RestartableRedisStore(() -> nativeClient(factory), factory.getPhase());
		}
		
		/** 다시 시작하면 팩토리가 새 클라이언트를 만들므로, 필요할 때마다 묻는다. */
		private static RedisClient nativeClient(LettuceConnectionFactory factory) {
			AbstractRedisClient nativeClient = factory.getRequiredNativeClient();
			
			if (!(nativeClient instanceof RedisClient)) {
				throw new RateLimitConfigurationException(
						"permitkit-redis does not support Redis Cluster", null);
			}
			
			return (RedisClient) nativeClient;
		}
	}
	
	/** Redis 모듈이 있고 사용자가 저장소를 등록하지 않았으면 Redis를 저장소로 사용 */
	@Configuration(proxyBeanMethods = false)
	@Order(2)
	@ConditionalOnClass(RedisRateLimitStore.class)
	@ConditionalOnMissingBean(RateLimitStore.class)
	@ConditionalOnProperty(name = "permitkit.store", havingValue = "redis", matchIfMissing = true)
	static class RedisConfiguration {
		
		@Bean
		RestartableRedisStore redisRateLimitStore(ObjectProvider<RedisClient> clients) {
			RedisClient client = clients.getIfAvailable();
			
			if (client == null) {
				throw new RateLimitConfigurationException(
						"permitkit-redis requires spring-boot-starter-data-redis or a RedisClient bean", null);
			}
			
			return new RestartableRedisStore(() -> client, 0);
		}
	}
	
	/** Micrometer가 있으면 판정 결과를 지표로 센다. */
	@Configuration(proxyBeanMethods = false)
	@ConditionalOnClass(MeterRegistry.class)
	@ConditionalOnSingleCandidate(MeterRegistry.class)
	static class MetricsConfiguration {
		
		@Bean
		MicrometerRateLimitListener micrometerRateLimitListener(MeterRegistry meters) {
			return new MicrometerRateLimitListener(meters);
		}
	}
	
	/** 사용자가 직접 켠 경우에만 예외를 HTTP 응답으로 바꾼다. */
	@Configuration(proxyBeanMethods = false)
	@ConditionalOnWebApplication(type = Type.SERVLET)
	@ConditionalOnBooleanProperty(name = "permitkit.web.exception-handler.enabled")
	static class WebConfiguration {
		
		@Bean
		RateLimitExceptionHandler rateLimitExceptionHandler() {
			return new RateLimitExceptionHandler();
		}
	}
}
