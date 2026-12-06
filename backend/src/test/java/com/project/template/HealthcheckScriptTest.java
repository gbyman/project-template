package com.project.template;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.DisabledOnOs;
import org.junit.jupiter.api.condition.OS;

import com.sun.net.httpserver.HttpServer;

/**
 * backend/healthcheck.sh 검증 (Docker HEALTHCHECK 용, 이미지에 curl/wget 이 없어 bash /dev/tcp 사용).
 * 준비 상태 경로가 200 이면 성공, 503·연결 거부·무응답은 실패여야 한다.
 */
@DisabledOnOs(OS.WINDOWS)
class HealthcheckScriptTest {

    private static final Path SCRIPT = Path.of("healthcheck.sh");
    private static final String READINESS = "/actuator/health/readiness";

    private HttpServer http;
    private ServerSocket silent;

    @AfterEach
    void stop() throws IOException {
        if (http != null) {
            http.stop(0);
        }
        if (silent != null) {
            silent.close();
        }
    }

    @Test
    void ready_exitsZero() throws Exception {
        AtomicReference<String> requested = new AtomicReference<>();
        int port = startHttp(200, requested);

        assertThat(run(port)).isZero();
        assertThat(requested.get()).isEqualTo(READINESS);
    }

    @Test
    void notReady503_exitsNonZero() throws Exception {
        int port = startHttp(503, new AtomicReference<>());

        assertThat(run(port)).isNotZero();
    }

    @Test
    void connectionRefused_exitsNonZero() throws Exception {
        int port;
        try (ServerSocket s = new ServerSocket(0, 1, InetAddress.getLoopbackAddress())) {
            port = s.getLocalPort();
        }

        assertThat(run(port)).isNotZero();
    }

    @Test
    void noResponse_exitsNonZeroWithinTimeout() throws Exception {
        silent = new ServerSocket(0, 1, InetAddress.getLoopbackAddress());
        Thread acceptor = Thread.ofVirtual().start(() -> {
            try (Socket ignored = silent.accept()) {
                Thread.sleep(Duration.ofSeconds(30));
            } catch (Exception e) {
                // 테스트 종료 시 소켓을 닫으면서 끝난다
            }
        });

        long start = System.nanoTime();
        int exit = run(silent.getLocalPort());
        Duration elapsed = Duration.ofNanos(System.nanoTime() - start);
        acceptor.interrupt();

        assertThat(exit).isNotZero();
        assertThat(elapsed).isLessThan(Duration.ofSeconds(5));
    }

    @Test
    void customPath_isRequested() throws Exception {
        AtomicReference<String> requested = new AtomicReference<>();
        int port = startHttp(200, requested);

        int exit = run(port, "/actuator/health/liveness");

        assertThat(exit).isZero();
        assertThat(requested.get()).isEqualTo("/actuator/health/liveness");
    }

    /** 모든 요청에 status 로 응답하고, 받은 경로를 기록하는 서버 */
    private int startHttp(int status, AtomicReference<String> requested) throws IOException {
        http = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        http.createContext("/", exchange -> {
            String path = exchange.getRequestURI().getPath();
            requested.set(path);
            byte[] body = "{\"status\":\"x\"}".getBytes();
            exchange.sendResponseHeaders(status, body.length);
            exchange.getResponseBody().write(body);
            exchange.close();
        });
        http.start();
        return http.getAddress().getPort();
    }

    private int run(int port, String... args) throws Exception {
        List<String> command = new ArrayList<>(List.of("bash", SCRIPT.toString()));
        command.addAll(List.of(args));
        ProcessBuilder pb = new ProcessBuilder(command).redirectErrorStream(true);
        pb.environment().put("SERVER_PORT", String.valueOf(port));
        Process p = pb.start();
        p.getInputStream().transferTo(OutputStream.nullOutputStream());
        if (!p.waitFor(10, TimeUnit.SECONDS)) {
            p.destroyForcibly();
            throw new AssertionError("healthcheck.sh did not finish within 10s");
        }
        return p.exitValue();
    }
}
