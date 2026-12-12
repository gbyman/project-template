package com.project.template.common.http;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.time.Duration;
import java.util.function.Supplier;

import com.project.template.common.logging.MdcKeys;
import com.project.template.common.logging.MdcUtils;
import com.project.template.common.masking.MaskingUtils;
import com.project.template.config.properties.AppProperties;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpRequest;
import org.springframework.http.client.ClientHttpRequestExecution;
import org.springframework.http.client.ClientHttpRequestInterceptor;
import org.springframework.http.client.ClientHttpResponse;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.HttpServerErrorException;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClient;

/**
 * 외부 API 연동용 표준 {@link RestClient} 팩토리.
 * <ul>
 *   <li>JDK {@link HttpClient} 기반 connect/read timeout 강제 (기본 {@code app.http.*}, Virtual Thread 친화)</li>
 *   <li>요청마다 현재 MDC {@code traceId} 를 {@code X-Trace-Id} 헤더로 자동 전파</li>
 *   <li>호출 메서드·경로(쿼리 마스킹)·상태·소요시간 access 로깅 (1초 초과 시 WARN)</li>
 *   <li>{@link #executeWithRetry} 로 일시적 5xx·네트워크 오류만 지수 백오프 재시도 (4xx 는 즉시 실패)</li>
 * </ul>
 */
@Slf4j
@Component
public class RestClientFactory {

    private static final long SLOW_CALL_MS = 1000;

    private final AppProperties.ExternalHttp defaults;

    public RestClientFactory(AppProperties properties) {
        this.defaults = properties.http();
    }

    public RestClient create(String serviceName, String baseUrl) {
        return builder(serviceName, baseUrl, defaults.connectTimeout(), defaults.readTimeout()).build();
    }

    public RestClient create(String serviceName, String baseUrl, Duration connectTimeout, Duration readTimeout) {
        return builder(serviceName, baseUrl, connectTimeout, readTimeout).build();
    }

    /** 커스텀 헤더·에러 핸들러가 필요할 때 기본 설정이 적용된 빌더를 돌려준다 */
    public RestClient.Builder builder(String serviceName, String baseUrl) {
        return builder(serviceName, baseUrl, defaults.connectTimeout(), defaults.readTimeout());
    }

    public RestClient.Builder builder(String serviceName, String baseUrl,
                                      Duration connectTimeout, Duration readTimeout) {
        HttpClient jdkClient = HttpClient.newBuilder()
                .connectTimeout(connectTimeout)
                .build();
        JdkClientHttpRequestFactory requestFactory = new JdkClientHttpRequestFactory(jdkClient);
        requestFactory.setReadTimeout(readTimeout);

        return RestClient.builder()
                .baseUrl(baseUrl)
                .requestFactory(requestFactory)
                .requestInterceptor(traceAndLoggingInterceptor(serviceName));
    }

    /**
     * 일시적 오류(5xx · 네트워크/타임아웃)에만 지수 백오프로 재시도한다.
     * 4xx({@link HttpClientErrorException})는 재시도하지 않고 즉시 {@link ExternalApiException} 으로 감싸 던진다.
     * ⚠ 멱등한 호출(GET · Idempotency-Key 가 있는 요청)에만 사용한다.
     */
    public <T> T executeWithRetry(String serviceName, int maxAttempts, Duration initialBackoff, Supplier<T> action) {
        int attempts = Math.max(1, maxAttempts);
        long delayMs = Math.max(0L, initialBackoff.toMillis());
        RuntimeException lastError = null;

        for (int attempt = 1; attempt <= attempts; attempt++) {
            try {
                return action.get();
            } catch (HttpClientErrorException e) {
                log.warn("[EXT] service={} client error status={}", serviceName, e.getStatusCode().value());
                throw new ExternalApiException(serviceName, e.getStatusCode().value(), e);
            } catch (HttpServerErrorException | ResourceAccessException e) {
                lastError = e;
                Integer status = e instanceof HttpServerErrorException se ? se.getStatusCode().value() : null;
                if (attempt == attempts) {
                    log.error("[EXT] service={} failed after {} attempts status={}", serviceName, attempts, status, e);
                    throw new ExternalApiException(serviceName, status, e);
                }
                log.warn("[EXT] service={} attempt {}/{} failed (status={}), retrying in {}ms",
                        serviceName, attempt, attempts, status, delayMs);
                sleepQuietly(delayMs);
                delayMs = Math.min(delayMs * 2, 10_000L);
            }
        }
        throw new ExternalApiException(serviceName, null, lastError);
    }

    private static ClientHttpRequestInterceptor traceAndLoggingInterceptor(String serviceName) {
        return (HttpRequest request, byte[] body, ClientHttpRequestExecution execution) -> {
            String traceId = MdcUtils.currentTraceId();
            if (traceId != null && !request.getHeaders().containsHeader(MdcKeys.TRACE_ID_HEADER)) {
                request.getHeaders().set(MdcKeys.TRACE_ID_HEADER, traceId);
            }
            long start = System.nanoTime();
            try {
                ClientHttpResponse response = execution.execute(request, body);
                long elapsedMs = (System.nanoTime() - start) / 1_000_000;
                int status = response.getStatusCode().value();
                String target = sanitizedTarget(request.getURI());
                if (elapsedMs >= SLOW_CALL_MS) {
                    log.warn("[EXT][SLOW] service={} {} {} | {} | {}ms",
                            serviceName, request.getMethod(), target, status, elapsedMs);
                } else {
                    log.info("[EXT] service={} {} {} | {} | {}ms",
                            serviceName, request.getMethod(), target, status, elapsedMs);
                }
                return response;
            } catch (IOException e) {
                long elapsedMs = (System.nanoTime() - start) / 1_000_000;
                log.warn("[EXT][ERROR] service={} {} {} | {}ms | {}",
                        serviceName, request.getMethod(), sanitizedTarget(request.getURI()), elapsedMs, e.getMessage());
                throw e;
            }
        };
    }

    private static String sanitizedTarget(URI uri) {
        String path = uri.getRawPath() != null ? uri.getRawPath() : "";
        String query = uri.getRawQuery();
        return query == null ? path : path + "?" + MaskingUtils.maskAll(query);
    }

    private static void sleepQuietly(long millis) {
        if (millis <= 0) {
            return;
        }
        try {
            Thread.sleep(millis);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("재시도 대기 중 중단되었습니다.", e);
        }
    }
}
