package io.github.seojs0823.permitkit.spring.internal;

import java.lang.reflect.Method;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.function.Supplier;

import org.springframework.aop.framework.autoproxy.AutoProxyUtils;
import org.springframework.beans.factory.SmartInitializingSingleton;
import org.springframework.beans.factory.config.ConfigurableListableBeanFactory;
import org.springframework.core.MethodIntrospector;
import org.springframework.core.MethodIntrospector.MetadataLookup;

import io.github.seojs0823.permitkit.RateLimitPolicy;
import io.github.seojs0823.permitkit.RateLimiters;
import io.github.seojs0823.permitkit.spring.RateLimit;
import io.github.seojs0823.permitkit.spring.RateLimitConfigurationException;

/**
 * 모든 빈의 {@link RateLimit}을 모아 {@link RateLimiters}를 만든다.
 * 
 * <p>싱글톤 빈이 모두 만들어진 뒤 한 번만 만들며, 그 전에는 사용할 수 없다.
 */
public final class RateLimitRegistry implements SmartInitializingSingleton, Supplier<RateLimiters> {

	private final ConfigurableListableBeanFactory beanFactory;
	private final RateLimiters.Builder builder;
	private final RateLimitPolicyFactory policyFactory = new RateLimitPolicyFactory();
	private final Map<String, RateLimitPolicy> configured;
	
	private volatile RateLimiters limiters;
	
	/**
	 * @param beanFactory 어노테이션을 찾을 빈이 있는 컨테이너
	 * @param builder 저장소와 리스너 등을 지정해 둔 빌더. 찾은 정책을 여기에 더한다
	 */
	public RateLimitRegistry(ConfigurableListableBeanFactory beanFactory, RateLimiters.Builder builder) {
		this(beanFactory, builder, Map.of());
	}
	
	/**
	 * @param beanFactory 어노테이션을 찾을 빈이 있는 컨테이너
	 * @param builder 저장소와 리스너 등을 지정해 둔 빌더. 찾은 정책을 여기에 더한다
	 * @param configured 설정 파일의 정책. 이름이 같은 어노테이션의 정책을 대체한다
	 */
	public RateLimitRegistry(ConfigurableListableBeanFactory beanFactory, RateLimiters.Builder builder,
			Map<String, RateLimitPolicy> configured) {
		this.beanFactory = Objects.requireNonNull(beanFactory, "beanFactory");
		this.builder = Objects.requireNonNull(builder, "builder");
		this.configured = Map.copyOf(configured);
	}

	/**
	 * @throws IllegalStateException 아직 {@code RateLimiters}를 만들지 않은 경우
	 */
	@Override
	public RateLimiters get() {
		if (limiters == null) {
			throw new IllegalStateException("rate limits are not ready until all singleton beans are created");
		}
		return limiters;
	}

	/** 싱글톤 빈이 모두 만들어진 직후 Spring이 한 번 호출 */
	@Override
	public void afterSingletonsInstantiated() {
		Map<String, RateLimitPolicy> policies = new LinkedHashMap<>(configured);
		for (String beanName : beanFactory.getBeanNamesForType(Object.class)) {
			Class<?> beanType = AutoProxyUtils.determineTargetClass(beanFactory, beanName);
			if (beanType != null) {
				collect(beanType, policies);
			}
		}
		policies.values().forEach(builder::policy);
		
		limiters = builder.build();
	}
	
	private void collect(Class<?> beanType, Map<String, RateLimitPolicy> policies) {
		MetadataLookup<RateLimit> lookup = method -> method.getAnnotation(RateLimit.class);
		Map<Method, RateLimit> methods = MethodIntrospector.selectMethods(beanType, lookup);
		
		methods.forEach((method, rateLimit) -> {
			if (configured.containsKey(rateLimit.name())) {
				return;
			}
			
			if (rateLimit.permits() == 0 && rateLimit.period().isEmpty()) {
				// 이름만 적었으면 빌더에 직접 등록한 정책을 사용
				return;
			}
			RateLimitPolicy policy = policyFactory.create(method, rateLimit);
			RateLimitPolicy existing = policies.putIfAbsent(policy.name(), policy);
			
			if (existing != null && !existing.equals(policy)) {
				throw new RateLimitConfigurationException(
						"conflicting rate limit policies with the same name: " + policy.name(), null);
			}
		});
	}
}
