package com.project.template.common.http;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import com.project.template.common.logging.MdcKeys;
import com.project.template.config.properties.AppProperties;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.slf4j.MDC;
import org.springframework.web.client.RestClient;

class RestClientFactoryTest {

    private HttpServer server;
    private String baseUrl;
    private RestClientFactory factory;

    @BeforeEach
    void setUp() throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.start();
        baseUrl = "http://127.0.0.1:" + server.getAddress().getPort();

        AppProperties props = mock(AppProperties.class);
        when(props.http()).thenReturn(new AppProperties.ExternalHttp(Duration.ofSeconds(2), Duration.ofSeconds(2)));
        factory = new RestClientFactory(props);
    }

    @AfterEach
    void tearDown() {
        MDC.clear();
        server.stop(0);
    }

    @Test
    void propagatesTraceIdHeaderFromMdc() {
        AtomicReference<String> receivedTraceId = new AtomicReference<>();
        server.createContext("/ping", exchange -> {
            receivedTraceId.set(exchange.getRequestHeaders().getFirst(MdcKeys.TRACE_ID_HEADER));
            byte[] body = "pong".getBytes(StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(200, body.length);
            exchange.getResponseBody().write(body);
            exchange.close();
        });

        MDC.put(MdcKeys.TRACE_ID, "trace12345678901");
        RestClient client = factory.create("erp", baseUrl);
        String body = client.get().uri("/ping").retrieve().body(String.class);

        assertThat(body).isEqualTo("pong");
        assertThat(receivedTraceId.get()).isEqualTo("trace12345678901");
    }

    @Test
    void retriesOn5xxAndSucceeds() {
        AtomicInteger calls = new AtomicInteger();
        server.createContext("/flaky", exchange -> {
            int n = calls.incrementAndGet();
            int status = n < 3 ? 503 : 200;
            byte[] body = (n < 3 ? "unavailable" : "ok").getBytes(StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(status, body.length);
            exchange.getResponseBody().write(body);
            exchange.close();
        });

        RestClient client = factory.create("erp", baseUrl);
        String result = factory.executeWithRetry("erp", 3, Duration.ofMillis(10),
                () -> client.get().uri("/flaky").retrieve().body(String.class));

        assertThat(result).isEqualTo("ok");
        assertThat(calls.get()).isEqualTo(3);
    }

    @Test
    void doesNotRetryOn4xx() {
        AtomicInteger calls = new AtomicInteger();
        server.createContext("/bad", exchange -> {
            calls.incrementAndGet();
            byte[] body = "bad".getBytes(StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(400, body.length);
            exchange.getResponseBody().write(body);
            exchange.close();
        });

        RestClient client = factory.create("erp", baseUrl);
        assertThatThrownBy(() -> factory.executeWithRetry("erp", 3, Duration.ofMillis(10),
                () -> client.get().uri("/bad").retrieve().body(String.class)))
                .isInstanceOfSatisfying(ExternalApiException.class, e -> {
                    assertThat(e.getServiceName()).isEqualTo("erp");
                    assertThat(e.getRemoteStatus()).isEqualTo(400);
                });
        assertThat(calls.get()).isEqualTo(1);
    }
}
