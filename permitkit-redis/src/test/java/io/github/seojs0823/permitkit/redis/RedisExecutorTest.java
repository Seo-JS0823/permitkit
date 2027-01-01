package io.github.seojs0823.permitkit.redis;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.stream.Stream;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;

import io.github.seojs0823.permitkit.Limit;
import io.github.seojs0823.permitkit.RateLimitPolicy;
import io.github.seojs0823.permitkit.RateLimitResult;
import io.github.seojs0823.permitkit.RateLimiter;
import io.github.seojs0823.permitkit.RateLimiters;
import io.lettuce.core.RedisClient;
import io.lettuce.core.RedisCommandExecutionException;
import io.lettuce.core.api.StatefulRedisConnection;
import io.lettuce.core.cluster.SlotHash;
import io.lettuce.core.codec.ByteArrayCodec;
import io.lettuce.core.codec.RedisCodec;
import io.lettuce.core.codec.StringCodec;
import io.lettuce.core.event.command.CommandListener;
import io.lettuce.core.event.command.CommandStartedEvent;

/**
 * {@link RedisExecutor}에 대한 테스트. 자바로 만든 알고리즘의 판정을 정답으로 삼아
 * 비교한다. {@code localhost:6399}에 Redis가 떠 있어야 한다.
 */
class RedisExecutorTest {

    private static final Duration ONE_MINUTE = Duration.ofMinutes(1);

    private static RedisClient client;
    private static StatefulRedisConnection<String, byte[]> connection;

    private final String key = "test:" + UUID.randomUUID();
    private final RedisExecutor redis = new RedisExecutor(connection);
    private Instant now = Instant.parse("2026-01-01T00:00:00Z");

    @BeforeAll
    static void connect() {
        client = RedisClient.create("redis://localhost:6399");
        connection = client.connect(RedisCodec.of(StringCodec.UTF8, ByteArrayCodec.INSTANCE));
    }

    @AfterAll
    static void disconnect() {
        connection.close();
        client.shutdown();
    }

    static Stream<List<Limit>> limits() {
	      return Stream.of(
	              List.of(Limit.fixedWindow(5, Duration.ofSeconds(10))),
	              List.of(Limit.tokenBucket(5, Duration.ofSeconds(10))),
	              // 토큰 하나를 채우는 시간이 나누어떨어지지 않는다.
	              List.of(Limit.tokenBucket(7, ONE_MINUTE)),
	              List.of(Limit.slidingWindowLog(5, Duration.ofSeconds(10))),
	              List.of(Limit.leakyBucket(5, Duration.ofSeconds(10))),
	              List.of(Limit.leakyBucket(7, ONE_MINUTE)),
	              // 버킷의 크기가 허용량보다 작거나 크다.
	              List.of(Limit.tokenBucket(5, Duration.ofSeconds(10), 2)),
	              List.of(Limit.tokenBucket(5, Duration.ofSeconds(10), 8)),
	              // 네 알고리즘을 함께 건다.
	              List.of(Limit.tokenBucket(5, Duration.ofSeconds(10), 3),
	                      Limit.fixedWindow(20, ONE_MINUTE),
	                      Limit.slidingWindowLog(30, Duration.ofMinutes(2)),
	                      Limit.leakyBucket(60, ONE_MINUTE)));
	  }

    @ParameterizedTest(name = "{index}번째 한도")
    @MethodSource("limits")
    @DisplayName("같은 순서로 요청하면 자바와 똑같이 판정한다")
    void decidesSameAsJava(List<Limit> limits) {
        RateLimiter java = RateLimiters.builder()
                .policy(new RateLimitPolicy("post", limits))
                .clock(() -> now)
                .build()
                .get("post");
        // 씨앗이 같으면 항상 같은 순서가 나오므로, 실패해도 그대로 재현할 수 있다.
        Random random = new Random(24);

        for (int i = 0; i < 1_000; i++) {
            RateLimitResult expected = java.tryAcquire(key);
            RedisExecutor.Result actual = redis.decide(key, limits, now);

            assertEquals(expected.isAllowed(), actual.allowed(), i + "번째 판정");
            // 자바는 나노초, Lua는 마이크로초로 올림하므로 아주 작은 차이는 허용한다.
            Duration difference = expected.retryAfter().minus(actual.retryAfter()).abs();
            assertTrue(difference.compareTo(Duration.ofMillis(1)) < 0,
                    i + "번째 대기 시간의 차이: " + difference);

            // 거부되면 가끔 다시 허용되는 순간으로 건너뛴다.
            boolean jump = !expected.isAllowed() && random.nextInt(5) == 0;
            now = now.plusMillis(jump
                    ? Math.ceilDiv(expected.retryAfter().toNanos(), 1_000_000)
                    : random.nextInt(2_000));
        }
    }

    @Test
    @DisplayName("한 키에 요청이 몰려도 한도만큼 정확히 허용한다")
    void allowsExactlyPermitsUnderConcurrency() throws Exception {
        // 토큰 하나가 채워지는 데 한 시간이 걸려, 테스트 중에는 새로 채워지지 않는다.
        Limit limit = Limit.tokenBucket(60, Duration.ofHours(60));
        List<Future<Boolean>> results = new ArrayList<>();
        try (ExecutorService pool = Executors.newFixedThreadPool(100)) {
            for (int i = 0; i < 100; i++) {
                results.add(pool.submit(() -> redis.decide(key, List.of(limit)).allowed()));
            }
        }

        int allowed = 0;
        for (Future<Boolean> result : results) {
            if (result.get()) {
                allowed++;
            }
        }
        assertEquals(60, allowed);
    }

    @Test
    @DisplayName("Redis의 시계로 토큰이 채워지면 다시 허용한다")
    void allowsAgainByRedisTime() throws InterruptedException {
        Limit limit = Limit.tokenBucket(1, Duration.ofMillis(300));
        assertTrue(redis.decide(key, List.of(limit)).allowed());

        RedisExecutor.Result rejected = redis.decide(key, List.of(limit));
        assertFalse(rejected.allowed());

        Thread.sleep(rejected.retryAfter().plusMillis(50));
        assertTrue(redis.decide(key, List.of(limit)).allowed());
    }

    @Test
    @DisplayName("허용량을 줄이면 모아 둔 토큰도 새 허용량까지만 남는다")
    void keepsTokensWithinNewPermits() {
        redis.decide(key, List.of(Limit.tokenBucket(10, ONE_MINUTE)), now);
        Limit reduced = Limit.tokenBucket(2, ONE_MINUTE);

        assertTrue(redis.decide(key, List.of(reduced), now).allowed());
        assertTrue(redis.decide(key, List.of(reduced), now).allowed());
        assertFalse(redis.decide(key, List.of(reduced), now).allowed());
    }

    @ParameterizedTest(name = "{index}번째 한도")
    @MethodSource("limits")
    @DisplayName("쓰지 않는 상태는 Redis에서 사라진다")
    void setsExpiration(List<Limit> limits) {
	      redis.decide(key, limits);
	      redis.decide(key, limits);
	
	      for (int i = 0; i < limits.size(); i++) {
	          long remaining = connection.sync().pttl(RedisExecutor.stateKey(key, i));
	          assertTrue(remaining > 0 && remaining <= limits.get(i).period().toMillis(),
	                  i + "번째 한도의 remaining: " + remaining);
	      }
	  }
    
    @Test
    @DisplayName("슬라이딩 윈도우 로그: 같은 시각에 온 요청도 하나씩 센다")
    void countsRequestsAtSameTime() {
        Limit limit = Limit.slidingWindowLog(3, ONE_MINUTE);

        assertTrue(redis.decide(key, List.of(limit), now).allowed());
        assertTrue(redis.decide(key, List.of(limit), now).allowed());
        assertTrue(redis.decide(key, List.of(limit), now).allowed());
        assertFalse(redis.decide(key, List.of(limit), now).allowed());
    }
    
    @Test
    @DisplayName("한 한도라도 거부하면 다른 한도도 소비하지 않는다")
    void consumesNothingWhenAnyLimitRejects() {
        List<Limit> limits = List.of(
                Limit.fixedWindow(3, ONE_MINUTE),
                Limit.fixedWindow(1, Duration.ofSeconds(1)));

        // 매초 두 번씩 요청하면 두 번째는 초당 한도에 걸린다.
        for (int second = 0; second < 3; second++) {
            assertTrue(redis.decide(key, limits, now).allowed(), second + "초의 첫 요청");
            assertFalse(redis.decide(key, limits, now).allowed(), second + "초의 둘째 요청");
            now = now.plusSeconds(1);
        }

        // 3번을 모두 썼으므로 이제 분당 한도에 걸린다.
        RedisExecutor.Result rejected = redis.decide(key, limits, now);
        assertFalse(rejected.allowed());
        assertEquals(Duration.ofSeconds(57), rejected.retryAfter());
    }

    @Test
    @DisplayName("한 사용자의 상태는 Redis Cluster에서도 같은 슬롯에 모인다")
    void keepsStatesInSameSlot() {
        assertEquals(SlotHash.getSlot(RedisExecutor.stateKey(key, 0)),
                SlotHash.getSlot(RedisExecutor.stateKey(key, 1)));
    }
    
    @Test
    @DisplayName("Redis가 스크립트를 잊었을 때만 전체를 다시 보낸다")
    void sendsWholeScriptOnlyWhenForgotten() {
        List<String> commands = new CopyOnWriteArrayList<>();
        RedisClient recordingClient = RedisClient.create("redis://localhost:6399");
        recordingClient.addListener(new CommandListener() {
            @Override
            public void commandStarted(CommandStartedEvent event) {
                commands.add(event.getCommand().getType().toString());
            }
        });

        try (var recording = recordingClient.connect(RedisCodec.of(StringCodec.UTF8, ByteArrayCodec.INSTANCE))) {
            RedisExecutor executor = new RedisExecutor(recording);
            List<Limit> limits = List.of(Limit.fixedWindow(2, ONE_MINUTE));
            connection.sync().scriptFlush();
            commands.clear();

            assertTrue(executor.decide(key, limits, now).allowed());
            assertTrue(executor.decide(key, limits, now).allowed());
            assertFalse(executor.decide(key, limits, now).allowed());

            assertEquals(List.of("EVALSHA", "EVAL", "EVALSHA", "EVALSHA"), commands);
        } finally {
            recordingClient.shutdown();
        }
    }
    
    @Test
    @DisplayName("스크립트를 잊은 것이 아닌 오류에는 다시 보내지 않는다")
    void doesNotResendOnOtherErrors() {
        List<String> commands = new CopyOnWriteArrayList<>();
        RedisClient recordingClient = RedisClient.create("redis://localhost:6399");
        recordingClient.addListener(new CommandListener() {
            @Override
            public void commandStarted(CommandStartedEvent event) {
                commands.add(event.getCommand().getType().toString());
            }
        });

        try (var recording = recordingClient.connect(RedisCodec.of(StringCodec.UTF8, ByteArrayCodec.INSTANCE))) {
            RedisExecutor executor = new RedisExecutor(recording);
            List<Limit> limits = List.of(Limit.fixedWindow(2, ONE_MINUTE));
            executor.decide(key, limits, now);
            // 해시가 있어야 할 자리에 문자열을 넣어, 스크립트가 실행 중에 실패하게 한다.
            connection.sync().set(RedisExecutor.stateKey(key, 0), new byte[] {1});
            commands.clear();

            assertThrows(RedisCommandExecutionException.class, () -> executor.decide(key, limits, now));

            assertEquals(List.of("EVALSHA"), commands);
        } finally {
            recordingClient.shutdown();
        }
    }
}