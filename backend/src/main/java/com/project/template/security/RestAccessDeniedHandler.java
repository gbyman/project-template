package com.project.template.security;

import com.project.template.common.audit.AuditActions;
import com.project.template.common.audit.AuditEvents;
import com.project.template.common.audit.AuditLogWriter;
import com.project.template.common.audit.AuditResult;
import com.project.template.common.exception.CommonErrorCode;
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
 * 인증된 사용자가 권한 없는 URL 을 호출하면 감사 로그에 ACCESS_DENIED 로 남긴다 (컨트롤러까지 오지 않아 @AuditLog 로는 못 잡는다).
 * 비밀번호 변경이 필요한 토큰의 거부(A103)는 화면 흐름 제어라 남기지 않는다.
 */
@Component
@ConditionalOnWebApplication   // 명령 모드(웹 서버 없음)에는 HandlerExceptionResolver 가 없다
public class RestAccessDeniedHandler implements AccessDeniedHandler {

    private final HandlerExceptionResolver resolver;
    private final AuditLogWriter auditLogWriter;

    public RestAccessDeniedHandler(@Qualifier("handlerExceptionResolver") HandlerExceptionResolver resolver,
                                   AuditLogWriter auditLogWriter) {
        this.resolver = resolver;
        this.auditLogWriter = auditLogWriter;
    }

    @Override
    public void handle(HttpServletRequest request, HttpServletResponse response,
                       AccessDeniedException accessDeniedException) {
        if (!(accessDeniedException instanceof PasswordChangeRequiredException)) {
            auditLogWriter.write(AuditEvents.fromRequest(request, null, AuditActions.ACCESS_DENIED, null, null, null,
                    null, AuditResult.FAILURE, CommonErrorCode.FORBIDDEN.code(),
                    request.getMethod() + " " + request.getRequestURI()));
        }
        resolver.resolveException(request, response, null, accessDeniedException);
    }
}
