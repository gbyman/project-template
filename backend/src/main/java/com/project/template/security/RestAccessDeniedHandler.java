package com.project.template.security;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.web.access.AccessDeniedHandler;
import org.springframework.stereotype.Component;
import org.springframework.web.servlet.HandlerExceptionResolver;

/**
 * 403 처리 - GlobalExceptionHandler 로 위임 (RestAuthenticationEntryPoint 참고).
 * 감사 기록(ACCESS_DENIED)은 GlobalExceptionHandler 가 남긴다 - 메서드 권한(@PreAuthorize) 거부와 한곳에서 처리.
 */
@Component
@ConditionalOnWebApplication   // 명령 모드(웹 서버 없음)에는 HandlerExceptionResolver 가 없다
public class RestAccessDeniedHandler implements AccessDeniedHandler {

    private final HandlerExceptionResolver resolver;

    public RestAccessDeniedHandler(@Qualifier("handlerExceptionResolver") HandlerExceptionResolver resolver) {
        this.resolver = resolver;
    }

    @Override
    public void handle(HttpServletRequest request, HttpServletResponse response,
                       AccessDeniedException accessDeniedException) {
        resolver.resolveException(request, response, null, accessDeniedException);
    }
}
