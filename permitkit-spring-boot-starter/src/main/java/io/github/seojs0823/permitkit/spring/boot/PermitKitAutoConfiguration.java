package io.github.seojs0823.permitkit.spring.boot;

import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.config.BeanDefinition;
import org.springframework.beans.factory.config.ConfigurableListableBeanFactory;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBooleanProperty;
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication.Type;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Role;

import io.github.seojs0823.permitkit.RateLimitListener;
import io.github.seojs0823.permitkit.RateLimitStore;
import io.github.seojs0823.permitkit.RateLimiters;
import io.github.seojs0823.permitkit.spring.internal.RateLimitAdvisor;
import io.github.seojs0823.permitkit.spring.internal.RateLimitExceptionHandler;
import io.github.seojs0823.permitkit.spring.internal.RateLimitRegistry;

/**
 * 의존성만 추가해도 {@code @RateLimit}이 동작하도록 필요한 빈을 등록한다.
 * 
 * <p>{@code permitkit.enabled=false}이면 아무것도 등록하지 않는다.
 */
@AutoConfiguration
@ConditionalOnBooleanProperty(name = "permitkit.enabled", matchIfMissing = true)
public class PermitKitAutoConfiguration {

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
