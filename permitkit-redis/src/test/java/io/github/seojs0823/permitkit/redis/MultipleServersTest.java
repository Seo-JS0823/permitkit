package io.github.seojs0823.permitkit.redis;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.io.BufferedReader;
import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import io.github.seojs0823.permitkit.RateLimitType;

/**
 * 서버 여러 대가 Redis 하나로 한도를 함께 쓰는지 확인한다(품질 속성 QA-04).
 * {@code localhost:6399}에 Redis가 떠 있어야 한다.
 */
class MultipleServersTest {

    /** 서버마다 시계가 어긋난 시간. 정확한 서버, 이틀 빠른 서버, 이틀 느린 서버다. */
    private static final List<String> CLOCK_OFFSETS = List.of("PT0S", "P2D", "P-2D");

    @ParameterizedTest
    @CsvSource({
            "FIXED_WINDOW, 300",
            "TOKEN_BUCKET, 300",
            "SLIDING_WINDOW_LOG, 300",
            // 리키 버킷은 간격을 지키므로 한꺼번에는 하나만 허용한다.
            "LEAKY_BUCKET, 1"
    })
    @Timeout(value = 60, threadMode = Timeout.ThreadMode.SEPARATE_THREAD)
    @DisplayName("시계가 서로 다른 서버 세 대가 동시에 요청해도 한도를 정확히 지킨다")
    void sharesLimitAcrossServers(RateLimitType type, int expected) throws Exception {
        String key = "test:" + UUID.randomUUID();
        List<Process> servers = new ArrayList<>();
        try {
            for (String offset : CLOCK_OFFSETS) {
                servers.add(startServer(type, key, offset));
            }
            // 세 대가 모두 준비된 뒤에 한꺼번에 출발시킨다.
            for (Process server : servers) {
                assertEquals("READY", server.inputReader().readLine());
            }
            for (Process server : servers) {
                server.outputWriter().write("GO\n");
                server.outputWriter().flush();
            }

            int allowed = 0;
            for (Process server : servers) {
                allowed += readAllowed(server);
            }
            assertEquals(expected, allowed);
        } finally {
            servers.forEach(Process::destroyForcibly);
        }
    }

    /** 이 테스트와 같은 Java와 클래스패스로 {@link ServerProcess}를 새 JVM에서 실행한다. */
    private static Process startServer(RateLimitType type, String key, String clockOffset)
            throws IOException {
        return new ProcessBuilder(
                Path.of(System.getProperty("java.home"), "bin", "java").toString(),
                "-cp", System.getProperty("java.class.path"),
                ServerProcess.class.getName(),
                type.name(), key, clockOffset)
                .redirectError(ProcessBuilder.Redirect.INHERIT)
                .start();
    }

    private static int readAllowed(Process server) throws Exception {
        BufferedReader output = server.inputReader();
        String allowed = output.readLine();
        server.waitFor(10, TimeUnit.SECONDS);
        assertEquals(0, server.exitValue());
        return Integer.parseInt(allowed);
    }
}