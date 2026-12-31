package io.github.seojs0823.permitkit.spring.internal;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Duration;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.aop.framework.autoproxy.DefaultAdvisorAutoProxyCreator;
import org.springframework.beans.factory.config.ConfigurableListableBeanFactory;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;
import org.springframework.http.ResponseEntity;
import org.springframework.mock.web.MockServletContext;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.context.support.AnnotationConfigWebApplicationContext;
import org.springframework.web.servlet.config.annotation.EnableWebMvc;

import io.github.seojs0823.permitkit.RateLimitType;
import io.github.seojs0823.permitkit.RateLimiters;
import io.github.seojs0823.permitkit.spring.RateLimit;
import io.github.seojs0823.permitkit.spring.RateLimitStoreException;

/**
 * {@link RateLimitExceptionHandler}에 대한 테스트.
 */
class RateLimitExceptionHandlerTest {

    @RestController
    static class PostController {

        @PostMapping("/posts")
        @RateLimit(name = "post", key = "#userId", permits = 1, period = "1m", type = RateLimitType.FIXED_WINDOW)
        public String create(@RequestParam String userId) {
            return "created";
        }

        /** 저장소 장애를 흉내 낸다. */
        @GetMapping("/broken-store")
        public String brokenStore() {
            throw new RateLimitStoreException("post", null);
        }
    }

    /** 많은 프로젝트에 있는, 모든 예외를 500으로 바꾸는 처리기. */
    @RestControllerAdvice
    static class CatchAllAdvice {

        @ExceptionHandler
        ResponseEntity<Void> handle(Exception e) {
            return ResponseEntity.internalServerError().build();
        }
    }

    @Configuration
    @EnableWebMvc
    @Import({CatchAllAdvice.class, RateLimitExceptionHandler.class, PostController.class})
    static class WebConfig {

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

    private final AnnotationConfigWebApplicationContext context = new AnnotationConfigWebApplicationContext();
    private MockMvc mvc;

    @BeforeEach
    void startContext() {
        context.setServletContext(new MockServletContext());
        context.register(WebConfig.class);
        context.refresh();
        mvc = MockMvcBuilders.webAppContextSetup(context).build();
    }

    @AfterEach
    void closeContext() {
        context.close();
    }

    @Test
    @DisplayName("한도를 넘으면 429와 Retry-After로 응답한다")
    void respondsTooManyRequests() throws Exception {
        mvc.perform(post("/posts").param("userId", "userA"))
                .andExpect(status().isOk())
                .andExpect(content().string("created"));

        mvc.perform(post("/posts").param("userId", "userA"))
                .andExpect(status().isTooManyRequests())
                .andExpect(header().string("Retry-After", "60"));
    }

    @Test
    @DisplayName("저장소 장애는 503으로 응답한다")
    void respondsServiceUnavailable() throws Exception {
        mvc.perform(get("/broken-store"))
                .andExpect(status().isServiceUnavailable());
    }

    @Test
    @DisplayName("남은 시간을 초 단위로 올림한다")
    void roundsUpSeconds() {
        assertEquals(1, RateLimitExceptionHandler.toSecondsRoundedUp(Duration.ofMillis(200)));
        assertEquals(2, RateLimitExceptionHandler.toSecondsRoundedUp(Duration.ofMillis(1_200)));
        assertEquals(3, RateLimitExceptionHandler.toSecondsRoundedUp(Duration.ofSeconds(3)));
    }
}