package io.github.seojs0823.permitkit.spring.internal;

import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.function.Supplier;

import org.apache.commons.logging.Log;
import org.apache.commons.logging.LogFactory;
import org.springframework.aop.framework.autoproxy.AutoProxyUtils;
import org.springframework.beans.factory.NoSuchBeanDefinitionException;
import org.springframework.beans.factory.SmartInitializingSingleton;
import org.springframework.beans.factory.config.ConfigurableListableBeanFactory;
import org.springframework.core.MethodIntrospector;
import org.springframework.core.MethodIntrospector.MetadataLookup;
import org.springframework.core.ReactiveAdapter;
import org.springframework.core.ReactiveAdapterRegistry;

import io.github.seojs0823.permitkit.OnStoreFailure;
import io.github.seojs0823.permitkit.RateLimitPolicy;
import io.github.seojs0823.permitkit.RateLimiters;
import io.github.seojs0823.permitkit.spring.RateLimit;
import io.github.seojs0823.permitkit.spring.RateLimitConfigurationException;
import io.github.seojs0823.permitkit.spring.RateLimitKeyGenerator;

/**
 * 모든 빈의 {@link RateLimit}을 모아 {@link RateLimiters}를 만든다.
 * 
 * <p>싱글톤 빈이 모두 만들어진 뒤 한 번만 만들며, 그 전에는 사용할 수 없다.
 */
public final class RateLimitRegistry implements SmartInitializingSingleton, Supplier<RateLimiters> {

	private static final Log log = LogFactory.getLog(RateLimitRegistry.class);
	
	private final ConfigurableListableBeanFactory beanFactory;
	private final RateLimiters.Builder builder;
	private final RateLimitPolicyFactory policyFactory = new RateLimitPolicyFactory();
	private final Map<String, RateLimitPolicy> configured;
	private final Map<String, OnStoreFailure> onStoreFailures;
	private final RateLimitKeyResolver keyResolver = new RateLimitKeyResolver();
	
	private volatile RateLimiters limiters;
	
	/**
	 * @param beanFactory 어노테이션을 찾을 빈이 있는 컨테이너
	 * @param builder 저장소와 리스너 등을 지정해 둔 빌더. 찾은 정책을 여기에 더한다
	 */
	public RateLimitRegistry(ConfigurableListableBeanFactory beanFactory, RateLimiters.Builder builder) {
		this(beanFactory, builder, Map.of(), Map.of());
	}
	
	/**
	 * @param beanFactory 어노테이션을 찾을 빈이 있는 컨테이너
	 * @param builder 저장소와 리스너 등을 지정해 둔 빌더. 찾은 정책을 여기에 더한다
	 * @param configured 설정 파일의 정책. 이름이 같은 어노테이션의 정책을 대체한다
	 * @param onStoreFailures 저장소 장애 시의 처리 방법을 따로 정한 정책의 이름과 그 방법
	 */
	public RateLimitRegistry(ConfigurableListableBeanFactory beanFactory, RateLimiters.Builder builder,
			Map<String, RateLimitPolicy> configured, Map<String, OnStoreFailure> onStoreFailures) {
		this.beanFactory = Objects.requireNonNull(beanFactory, "beanFactory");
		this.builder = Objects.requireNonNull(builder, "builder");
		this.configured = Map.copyOf(configured);
		this.onStoreFailures = Map.copyOf(onStoreFailures);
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

	/**
	 * @param beanName {@link RateLimit#keyGenerator()}에 적은 빈의 이름
	 */
	public RateLimitKeyGenerator keyGenerator(String beanName) {
		return beanFactory.getBean(beanName, RateLimitKeyGenerator.class);
	}
	
	/** 싱글톤 빈이 모두 만들어진 직후 Spring이 한 번 호출 */
	@Override
	public void afterSingletonsInstantiated() {
		Map<String, RateLimitPolicy> policies = new LinkedHashMap<>(configured);
		Map<String, Method> usages = new LinkedHashMap<>();
		for (String beanName : beanFactory.getBeanNamesForType(Object.class)) {
			Class<?> beanType = AutoProxyUtils.determineTargetClass(beanFactory, beanName);
			if (beanType != null) {
				collect(beanType, policies, usages);
			}
		}
		policies.values().forEach(policy -> {
			OnStoreFailure onStoreFailure = onStoreFailures.get(policy.name());
			if (onStoreFailure == null) {
				builder.policy(policy);
			} else {
				builder.policy(policy, onStoreFailure);
			}
		});
		
		RateLimiters built = builder.build();
		requirePolicies(built, usages);
		warnUnusedPolicies(usages);
		limiters = built;
	}
	
	private void collect(Class<?> beanType, Map<String, RateLimitPolicy> policies, Map<String, Method> usages) {
		MetadataLookup<RateLimit> lookup = method -> method.getAnnotation(RateLimit.class);
		Map<Method, RateLimit> methods = MethodIntrospector.selectMethods(beanType, lookup);
		
		methods.forEach((method, rateLimit) -> {
			usages.putIfAbsent(rateLimit.name(), method);
			
			checkProxyable(method);
			checkNotReactive(method);
			checkMaxWait(method, rateLimit);
			checkKeyGenerator(method, rateLimit);
			checkKey(method, rateLimit);
			
			if (configured.containsKey(rateLimit.name())) {
				log.info("permitkit.policies." + rateLimit.name() + " is applied to @RateLimit on " + describe(method));
				return;
			}
			
			if (   rateLimit.permits() == 0 
					&& rateLimit.period().isEmpty()
					&& rateLimit.burst() == 0
					&& rateLimit.limits().length == 0) {
				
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
	
	/** 정책이 없는 이름을 쓰는 메서드가 있으면 시작을 멈춘다. */
	private static void requirePolicies(RateLimiters built, Map<String, Method> usages) {
		usages.forEach((name, method) -> {
			try {
				built.get(name);
			} catch (IllegalArgumentException e) {
				throw new RateLimitConfigurationException(
						"no policy named " + name + " for @RateLimit on " + describe(method), e);
			}
		});
	}
	
	/** 설정 파일에 적었지만 아무도 쓰지 않은 정책을 알린다. */
	private void warnUnusedPolicies(Map<String, Method> usages) {
		for (String name : configured.keySet()) {
			if (!usages.containsKey(name)) {
				log.warn("permitkit.policies." + name + " is not used by any @RateLimit, used names: "
						+ usages.keySet());
			}
		}
	}
	
	private static void checkProxyable(Method method) {
		int modifiers = method.getModifiers();
		if (   Modifier.isPrivate(modifiers)
				|| Modifier.isStatic(modifiers)
				|| Modifier.isFinal(modifiers)) {
			throw new RateLimitConfigurationException(
					"@RateLimit cannot be applied to private, static or final method: "
					+ describe(method), null);
		}
	}
	
	/** {@code Mono}처럼 나중에 실행되는 값을 돌려주면 횟수를 셀 수 없으므로 시작을 멈춘다. */
	private static void checkNotReactive(Method method) {
		ReactiveAdapter adapter = ReactiveAdapterRegistry.getSharedInstance().getAdapter(method.getReturnType());
		if (adapter != null && adapter.getDescriptor().isDeferred()) {
			throw new RateLimitConfigurationException(
					"@RateLimit does not support reactive return type " +
					method.getReturnType().getSimpleName() + ": " + describe(method), null);
		}
	}
	
	/** 기다릴 시간을 잘못 적었으면 시작을 멈춘다. */
	private static void checkMaxWait(Method method, RateLimit rateLimit) {
		if (rateLimit.maxWait().isEmpty()) {
			return;
		}
		try {
			PeriodParser.parse(rateLimit.maxWait());
		} catch (IllegalArgumentException e) {
			throw new RateLimitConfigurationException(
					"invalid maxWait on " + describe(method) + ": " + e.getMessage(), e);
		}
	}
	
	private void checkKeyGenerator(Method method, RateLimit rateLimit) {
		String beanName = rateLimit.keyGenerator();
		if (beanName.isEmpty()) {
			return;
		}
		if (!rateLimit.key().isEmpty()) {
			throw new RateLimitConfigurationException(
					"invalid @RateLimit on " + describe(method) + ": use either key or keyGenerator, not both", null);
		}
		try {
			if (!beanFactory.isTypeMatch(beanName, RateLimitKeyGenerator.class)) {
				throw new RateLimitConfigurationException(
						"bean " + beanName + " for @RateLimit on " + describe(method)
						+ " is not a RateLimitKeyGenerator", null);
			}
		} catch (NoSuchBeanDefinitionException e) {
			throw new RateLimitConfigurationException(
					"no RateLimitKeyGenerator bean named " + beanName + " for @RateLimit on "
					+ describe(method), e);
		}
	}
	
	private void checkKey(Method method, RateLimit rateLimit) {
		if (rateLimit.key().isEmpty()) {
			return;
		}
		try {
			keyResolver.validate(rateLimit.key(), method);
		} catch (IllegalArgumentException e) {
			throw new RateLimitConfigurationException(
					"invalid key on " + describe(method) + ": " + e.getMessage(), e);
		}
	}
	
	private static String describe(Method method) {
		return method.getDeclaringClass().getSimpleName() + "." + method.getName();
	}
}
