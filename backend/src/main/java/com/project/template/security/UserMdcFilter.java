package com.project.template.security;

import java.io.IOException;

import com.project.template.common.logging.MdcKeys;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.slf4j.MDC;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * JWT 인증 직후 실행되어 MDC 에 userId(loginId)를 넣는다 → 모든 로그에 "누가" 요청했는지 기록.
 * (bean 으로 등록하지 않고 SecurityConfig 에서 직접 생성 - 서블릿 필터로 중복 등록 방지)
 */
public class UserMdcFilter extends OncePerRequestFilter {

    /** async dispatch(SSE 타임아웃·연결 끊김 처리)의 로그에도 userId 를 남긴다 */
    @Override
    protected boolean shouldNotFilterAsyncDispatch() {
        return false;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        SecurityUtils.currentLoginId().ifPresent(id -> {
            MDC.put(MdcKeys.USER_ID, id);
            request.setAttribute(MdcKeys.USER_ID_ATTRIBUTE, id);
        });
        try {
            chain.doFilter(request, response);
        } finally {
            MDC.remove(MdcKeys.USER_ID);
        }
    }
}
