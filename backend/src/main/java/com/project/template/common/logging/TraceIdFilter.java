package com.project.template.common.logging;

import java.io.IOException;
import java.util.regex.Pattern;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.slf4j.MDC;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * 요청마다 traceId 를 MDC 에 넣는다. 가장 먼저 실행되어야 하므로 HIGHEST_PRECEDENCE.
 * <ul>
 *   <li>프론트가 보낸 X-Trace-Id 가 있으면 재사용 (FE 콘솔 로그 ↔ BE 로그 연결)</li>
 *   <li>없으면 생성</li>
 *   <li>응답 헤더 X-Trace-Id 로 돌려줌</li>
 * </ul>
 */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE)
public class TraceIdFilter extends OncePerRequestFilter {

    /** 로그 인젝션 방지: 헤더 값은 영숫자/하이픈 64자 이내만 허용 */
    private static final Pattern SAFE_TRACE_ID = Pattern.compile("^[A-Za-z0-9-]{8,64}$");

    /** 비동기 응답(SSE)의 async dispatch 에서 같은 traceId 를 다시 쓰기 위해 요청에 보관 */
    private static final String TRACE_ID_ATTRIBUTE = TraceIdFilter.class.getName() + ".traceId";

    /** async dispatch(SSE 타임아웃·연결 끊김 처리)의 로그에도 traceId 를 남긴다 */
    @Override
    protected boolean shouldNotFilterAsyncDispatch() {
        return false;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        if (isAsyncDispatch(request)) {
            if (request.getAttribute(TRACE_ID_ATTRIBUTE) instanceof String traceId) {
                MDC.put(MdcKeys.TRACE_ID, traceId);
            }
        } else {
            String incoming = request.getHeader(MdcKeys.TRACE_ID_HEADER);
            String traceId = (incoming != null && SAFE_TRACE_ID.matcher(incoming).matches())
                    ? incoming : MdcUtils.newTraceId();
            MDC.put(MdcKeys.TRACE_ID, traceId);
            request.setAttribute(TRACE_ID_ATTRIBUTE, traceId);
            response.setHeader(MdcKeys.TRACE_ID_HEADER, traceId);
        }
        try {
            chain.doFilter(request, response);
        } finally {
            MDC.clear();
        }
    }
}
