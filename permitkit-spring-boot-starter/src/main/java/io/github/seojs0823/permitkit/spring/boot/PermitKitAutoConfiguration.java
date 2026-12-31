package io.github.seojs0823.permitkit.spring.boot;

import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.config.BeanDefinition;
import org.springframework.beans.factory.config.ConfigurableListableBeanFactory;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBooleanProperty;
import org.springframework.boot.autoconfigure.condition.ConditionalOnClass;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication.Type;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Role;

import io.github.seojs0823.permitkit.RateLimitListener;
import io.github.seojs0823.permitkit.RateLimitStore;
import io.github.seojs0823.permitkit.RateLimiters;
import io.github.seojs0823.permitkit.redis.RedisRateLimitStore;
import io.github.seojs0823.permitkit.spring.RateLimitConfigurationException;
import io.github.seojs0823.permitkit.spring.internal.RateLimitAdvisor;
import io.github.seojs0823.permitkit.spring.internal.RateLimitExceptionHandler;
import io.github.seojs0823.permitkit.spring.internal.RateLimitRegistry;
import io.lettuce.core.RedisClient;

/**
 * 의존성만 추가해도 {@code @RateLimit}이 동작하도록 필요한 빈을 등록한다.
 * 
 * <p>{@code permitkit.enabled=false}이면 아무것도 등록하지 않는다.
 */
@AutoConfiguration
@ConditionalOnBooleanProperty(name = "permitkit.enabled", matchIfMissing = true)
public final class PermitKitAutoConfiguration {

	@Bean
	@Role(BeanDefinition.ROLE_INFRASTRUCTURE)
	static RateLimitRegistry rateLimitRegistry(ConfigurableListableBeanFactory beanFactory,
			ObjectProvider<RateLimitStore> store, ObjectProvider<RateLimitListener> listeners) {
		RateLimiters.Builder builder = RateLimiters.builder();
		store.ifAvailable(builder::store);
		listeners.orderedStream().forEach(listener -> {
			builder.listener(listener);
		});
		return new RateLimitRegistry(beanFactory, builder);
	}
	
	@Bean
	@Role(BeanDefinition.ROLE_INFRASTRUCTURE)
	static RateLimitAdvisor rateLimitAdvisor(ObjectProvider<RateLimitRegistry> registry) {
		return new RateLimitAdvisor(() -> registry.getObject().get());
	}
	
	/** Redis 모듈이 있고 사용자가 저장소를 등록하지 않았으면 Redis를 저장소로 사용 */
	@Configuration(proxyBeanMethods = false)
	@ConditionalOnClass(RedisRateLimitStore.class)
	@ConditionalOnMissingBean(RateLimitStore.class)
	@ConditionalOnProperty(name = "permitkit.store", havingValue = "redis", matchIfMissing = true)
	static class RedisConfiguration {
		
		@Bean
		RedisRateLimitStore redisRateLimitStore(ObjectProvider<RedisClient> clients) {
			RedisClient client = clients.getIfAvailable();
			
			if (client == null) {
				throw new RateLimitConfigurationException("permitkit-redis requires a RedisClient bean", null);
			}
			
			return new RedisRateLimitStore(client);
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
