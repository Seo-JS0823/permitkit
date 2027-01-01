package io.github.seojs0823.permitkit.spring.internal;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.aop.framework.autoproxy.DefaultAdvisorAutoProxyCreator;
import org.springframework.beans.factory.BeanCreationException;
import org.springframework.beans.factory.InitializingBean;
import org.springframework.beans.factory.config.ConfigurableListableBeanFactory;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Lazy;

import io.github.seojs0823.permitkit.RateLimitType;
import io.github.seojs0823.permitkit.RateLimiters;
import io.github.seojs0823.permitkit.spring.Limit;
import io.github.seojs0823.permitkit.spring.RateLimit;
import io.github.seojs0823.permitkit.spring.RateLimitConfigurationException;
import io.github.seojs0823.permitkit.spring.RateLimitExceededException;

/**
 * {@link RateLimitRegistry}에 대한 테스트.
 */
class RateLimitRegistryTest {

		static class NameOnlyService {
				
				@RateLimit(name = "search")
				public String search() {
						return "found";
				}
		}
		
		@Test
		@DisplayName("이름만 적었는데 그 이름의 정책이 없으면 시작하지 않는다")
		void rejectsMissingPolicy() {
				RateLimitConfigurationException e = assertThrows(RateLimitConfigurationException.class,
						() -> start(NameOnlyService.class));
				
				assertTrue(e.getMessage().contains("NameOnlyService.search"));
		}
		
		static class WrongWaitService {
				
				@RateLimit(name = "post", permits = 1, period = "1m", maxWait = "soon")
				public String create() {
						return "created";
				}
		}
		
		static class SearchService {
				
				@RateLimit(name = "search", limits = {
						@Limit(permits = 5, period = "1h"),
						@Limit(permits = 2, period = "1d", type = RateLimitType.FIXED_WINDOW)
				})
				public String search() {
						return "found";
				}
		}
		
		static class MixedService {
				
				@RateLimit(name = "search", permits = 5, period = "1h", limits = @Limit(permits = 2, period = "1d"))
				public String search() {
						return "found";
				}
		}
	
    static class PostService {

        @RateLimit(name = "post", key = "#userId", permits = 1, period = "1m", type = RateLimitType.FIXED_WINDOW)
        public String create(String userId) {
            return "created by " + userId;
        }

        @RateLimit(name = "post", key = "#userId", permits = 1, period = "1m", type = RateLimitType.FIXED_WINDOW)
        public String update(String userId) {
            return "updated by " + userId;
        }
    }

    static class ConflictingService {

        @RateLimit(name = "post", key = "#userId", permits = 999, period = "1m")
        public String create(String userId) {
            return "created by " + userId;
        }
    }
    
    static class PrivateMethodService {
    		
    		@RateLimit(name = "post", permits = 1, period = "1m")
    		private String create() {
    				return "created";
    		}
    }
    
    static class StaticMethodService {
    		
    		@RateLimit(name = "post", permits = 1, period = "1m")
    		public static String create() {
    				return "created";
    		}
    }
    
    static class FinalMethodService {
    		
    		@RateLimit(name = "post", permits = 1, period = "1m")
    		public final String create() {
    				return "created";
    		}
    }
    
    static class WrongKeyService {
    		
    		@RateLimit(name = "post", key = "#usrId", permits = 1, period = "1m")
    		public String create(String userId) {
    				return "created by " + userId;
    		}
    }
    
    static class BurstOnlyService {
    		
    		@RateLimit(name = "post", burst = 10)
    		public String create() {
    				return "created";
    		}
    }

    /** 초기화하는 도중에 제한된 메서드를 부른다. */
    static class EagerCaller implements InitializingBean {

        private final PostService service;

        EagerCaller(PostService service) {
            this.service = service;
        }

        @Override
        public void afterPropertiesSet() {
            service.create("userA");
        }
    }

    /** 사용자가 정책을 하나도 등록하지 않는 설정. */
    @Configuration
    static class RateLimitConfig {

        @Bean
        static DefaultAdvisorAutoProxyCreator autoProxyCreator() {
            return new DefaultAdvisorAutoProxyCreator();
        }

        @Bean
        RateLimitRegistry rateLimitRegistry(ConfigurableListableBeanFactory beanFactory) {
            return new RateLimitRegistry(beanFactory, RateLimiters.builder());
        }

        @Bean
        RateLimitAdvisor rateLimitAdvisor(RateLimitRegistry registry) {
            return new RateLimitAdvisor(registry);
        }
    }

    @Configuration
    static class LazyConfig {

        @Bean
        @Lazy
        PostService postService() {
            return new PostService();
        }
    }
    
    @Test
    @DisplayName("burst만 적으면 이름만 적은 것으로 보지 않고 시작을 멈춘다")
    void rejectesBurstOnly() {
    		RateLimitConfigurationException e = assertThrows(RateLimitConfigurationException.class,
    				() -> start(BurstOnlyService.class));
    		
    		assertTrue(e.getMessage().contains("invalid @RateLimit on BurstOnlyService.create"));
    }
    
    @Test
    @DisplayName("키에 없는 매개변수를 적으면 시작하지 않는다")
    void rejectsInvalidKey() {
    		RateLimitConfigurationException e = assertThrows(RateLimitConfigurationException.class,
    				() -> start(WrongKeyService.class));
    		
    		assertTrue(e.getMessage().contains("invalid key on WrongKeyService.create"));
    }
    
    @ParameterizedTest
    @ValueSource(classes = {
    		PrivateMethodService.class, StaticMethodService.class, FinalMethodService.class
    })
    @DisplayName("프록시가 대신 받을 수 없는 메서드에 붙이면 시작하지 않는다")
    void rejectsMethodThatCannotBeProxied(Class<?> bean) {
        RateLimitConfigurationException e = assertThrows(RateLimitConfigurationException.class,
        		() -> start(bean));

        assertTrue(e.getMessage().contains(bean.getSimpleName() + ".create"));
    }
    
    @Test
    @DisplayName("maxWait를 잘못 적으면 시작하지 않는다")
    void rejectsInvalidMaxWait() {
    		RateLimitConfigurationException e = assertThrows(RateLimitConfigurationException.class,
    				() -> start(WrongWaitService.class));
    		
    		assertTrue(e.getMessage().contains("invalid maxWait on WrongWaitService.create"));
    }

    @Test
    @DisplayName("어노테이션에 적은 여러 한도를 모두 지켜야 한다")
    void appliesEveryLimit() {
    		try (var context = start(SearchService.class)) {
    				SearchService service = context.getBean(SearchService.class);
    				
    				service.search();
    				service.search();
    				assertThrows(RateLimitExceededException.class, service::search);
    		}
    }
    
    @Test
    @DisplayName("limits와 permits를 함께 적으면 시작하지 않는다")
    void rejectsLimitsWithPermits() {
    		RateLimitConfigurationException e = assertThrows(RateLimitConfigurationException.class,
    				() -> start(MixedService.class));
    		
    		assertTrue(e.getMessage().contains("not both"));
    }
    
    @Test
    @DisplayName("어노테이션에 적은 한도만으로 제한한다")
    void appliesAnnotatedLimit() {
        try (var context = start(PostService.class)) {
            PostService service = context.getBean(PostService.class);

            assertEquals("created by userA", service.create("userA"));
            assertThrows(RateLimitExceededException.class, () -> service.create("userA"));
        }
    }

    @Test
    @DisplayName("이름과 내용이 같은 정책은 한도를 함께 쓴다")
    void sharesSamePolicy() {
        try (var context = start(PostService.class)) {
            PostService service = context.getBean(PostService.class);

            service.create("userA");
            assertThrows(RateLimitExceededException.class, () -> service.update("userA"));
        }
    }

    @Test
    @DisplayName("아직 만들어지지 않은 지연 빈의 정책도 찾는다")
    void findsLazyBean() {
        try (var context = start(LazyConfig.class)) {
            PostService service = context.getBean(PostService.class);

            assertEquals("created by userA", service.create("userA"));
        }
    }

    @Test
    @DisplayName("이름은 같은데 내용이 다른 정책이 있으면 시작하지 않는다")
    void rejectsConflictingPolicies() {
        assertThrows(RateLimitConfigurationException.class,
                () -> start(PostService.class, ConflictingService.class));
    }

    @Test
    @DisplayName("빈이 모두 만들어지기 전에 부르면 이유를 알려 준다")
    void rejectsCallBeforeReady() {
        BeanCreationException e = assertThrows(BeanCreationException.class,
                () -> start(PostService.class, EagerCaller.class));

        assertInstanceOf(IllegalStateException.class, e.getRootCause());
    }

    private static AnnotationConfigApplicationContext start(Class<?>... beans) {
        AnnotationConfigApplicationContext context = new AnnotationConfigApplicationContext();
        context.register(RateLimitConfig.class);
        context.register(beans);
        context.refresh();
        return context;
    }
}