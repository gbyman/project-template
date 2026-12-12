package com.project.template.common.logging;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.List;

import com.project.template.common.masking.MaskingUtils;
import com.project.template.config.properties.AppProperties;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.extern.slf4j.Slf4j;
import org.slf4j.MDC;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;
import org.springframework.web.util.ContentCachingRequestWrapper;
import org.springframework.web.util.ContentCachingResponseWrapper;

/**
 * 요청/응답 access 로그.
 * <pre>
 * [REQ] POST /api/orders?page=0 | 201 | 35ms
 * [REQ-BODY] {"title":"...","password":"****"}     (app.request-log.include-body=true 일 때, DEBUG)
 * </pre>
 * - body 는 JSON 만, 최대 maxBodyLength 까지, 마스킹 후 기록
 * - 파일 업로드/다운로드(multipart, octet-stream)는 body 를 캐싱하지 않는다
 * - SSE 스트림(Accept: text/event-stream)은 body 를 캐싱하지 않는다 (캐싱하면 스트림이 끝날 때 한 번에 나감)
 * - 1초 이상 걸린 요청은 WARN (slow request)
 */
@Slf4j
@Component
@Order(Ordered.HIGHEST_PRECEDENCE + 1)
public class RequestLoggingFilter extends OncePerRequestFilter {

    private static final long SLOW_REQUEST_MS = 1000;
    private static final List<String> EXCLUDE_PREFIXES =
            List.of("/actuator", "/swagger-ui", "/v3/api-docs", "/favicon.ico");
    private static final List<String> BINARY_ENDPOINT_HINTS = List.of("/files", "/excel", "/download");

    private final AppProperties.RequestLog props;

    public RequestLoggingFilter(AppProperties appProperties) {
        this.props = appProperties.requestLog();
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        if (!props.enabled()) {
            return true;
        }
        String uri = request.getRequestURI();
        return EXCLUDE_PREFIXES.stream().anyMatch(uri::startsWith);
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        boolean captureBody = props.includeBody() && log.isDebugEnabled()
                && isJson(request.getContentType()) && !isBinaryEndpoint(request.getRequestURI())
                && !isEventStream(request);
        HttpServletRequest req = captureBody
                ? new ContentCachingRequestWrapper(request, props.maxBodyLength()) : request;
        ContentCachingResponseWrapper res = captureBody ? new ContentCachingResponseWrapper(response) : null;

        long start = System.nanoTime();
        try {
            chain.doFilter(req, res != null ? res : response);
        } finally {
            long elapsedMs = (System.nanoTime() - start) / 1_000_000;
            int status = response.getStatus();
            String query = request.getQueryString();
            String path = request.getRequestURI() + (query != null ? "?" + MaskingUtils.maskAll(query) : "");

            // 이 필터는 보안 체인 바깥이라 UserMdcFilter 가 넣은 userId 가 이미 지워졌다 - 요청 속성에서 다시 넣는다
            Object userId = request.getAttribute(MdcKeys.USER_ID_ATTRIBUTE);
            boolean putUserId = userId != null && MDC.get(MdcKeys.USER_ID) == null;
            if (putUserId) {
                MDC.put(MdcKeys.USER_ID, userId.toString());
            }
            try {
                if (elapsedMs >= SLOW_REQUEST_MS) {
                    log.warn("[REQ][SLOW] {} {} | {} | {}ms", request.getMethod(), path, status, elapsedMs);
                } else {
                    log.info("[REQ] {} {} | {} | {}ms", request.getMethod(), path, status, elapsedMs);
                }
            } finally {
                if (putUserId) {
                    MDC.remove(MdcKeys.USER_ID);
                }
            }

            if (captureBody) {
                logBody("[REQ-BODY]", ((ContentCachingRequestWrapper) req).getContentAsByteArray());
                logBody("[RES-BODY]", res.getContentAsByteArray());
                res.copyBodyToResponse();   // 반드시 호출해야 실제 응답이 나간다
            }
        }
    }

    private void logBody(String label, byte[] body) {
        if (body.length == 0) {
            return;
        }
        int len = Math.min(body.length, props.maxBodyLength());
        String text = new String(body, 0, len, StandardCharsets.UTF_8);
        log.debug("{} {}{}", label, MaskingUtils.maskAll(text), body.length > len ? "...(truncated)" : "");
    }

    /** 파일/엑셀 다운로드는 응답 전체가 메모리에 버퍼링되지 않도록 body 캡처 제외 */
    private static boolean isBinaryEndpoint(String uri) {
        return BINARY_ENDPOINT_HINTS.stream().anyMatch(uri::contains);
    }

    /** SSE 는 응답을 모으면 실시간 전송이 깨진다 */
    private static boolean isEventStream(HttpServletRequest request) {
        String accept = request.getHeader(HttpHeaders.ACCEPT);
        return accept != null && accept.contains(MediaType.TEXT_EVENT_STREAM_VALUE);
    }

    private static boolean isJson(String contentType) {
        if (contentType == null) {
            return true;    // GET 등 body 없는 요청도 응답 body 는 기록
        }
        return contentType.startsWith(MediaType.APPLICATION_JSON_VALUE);
    }
}
