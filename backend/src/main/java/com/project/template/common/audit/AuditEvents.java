package com.project.template.common.audit;

import com.project.template.common.exception.CommonErrorCode;
import com.project.template.common.logging.MdcUtils;
import com.project.template.common.util.ClientIpUtils;
import com.project.template.security.SecurityUtils;
import jakarta.servlet.http.HttpServletRequest;

/**
 * 웹 요청에서 감사 이벤트 만들기 - 행위자는 로그인 토큰 → {@link AuditContext#actor} → {@code anonymous} 순.
 * IP 는 {@code getRemoteAddr()} (server.request.header.forwarded.strategy=framework 이면 프록시 뒤 실제 접속 IP).
 */
public final class AuditEvents {

    public static final String ANONYMOUS = "anonymous";

    private AuditEvents() {
    }

    /** {@code @AuditLog} 요청 (AuditLogInterceptor). 건수·사유·인증 전 행위자는 ctx 에서 읽는다 */
    static AuditEvent fromRequest(HttpServletRequest request, AuditContext ctx, String action, String targetType,
                                  String targetIds, AuditResult result, String errorCode, String detail) {
        return event(request, Actor.of(ctx), action, targetType, targetIds, ctx.countValue(), ctx.reason(), result,
                errorCode, detail);
    }

    /** 권한 없는 URL 호출 - 컨트롤러까지 오지 않아 {@code @AuditLog} 로는 못 잡는다 (RestAccessDeniedHandler) */
    public static AuditEvent accessDenied(HttpServletRequest request) {
        return event(request, Actor.of(null), AuditActions.ACCESS_DENIED, null, null, null, null, AuditResult.FAILURE,
                CommonErrorCode.FORBIDDEN.code(), request.getMethod() + " " + request.getRequestURI());
    }

    private static AuditEvent event(HttpServletRequest request, Actor actor, String action, String targetType,
                                    String targetIds, Integer targetCount, String reason, AuditResult result,
                                    String errorCode, String detail) {
        return new AuditEvent(actor.id(), actor.loginId(), actor.role(), ClientIpUtils.resolve(request),
                MdcUtils.currentTraceId(), action, targetType, targetIds, targetCount, reason, result, errorCode, detail);
    }

    private record Actor(Long id, String loginId, String role) {

        static Actor of(AuditContext ctx) {
            var loginId = SecurityUtils.currentLoginId();
            if (loginId.isPresent()) {
                return new Actor(SecurityUtils.currentUserId().orElse(null), loginId.get(),
                        SecurityUtils.currentRole().orElse(null));
            }
            if (ctx != null && ctx.actorLoginId() != null) {
                return new Actor(ctx.actorId(), ctx.actorLoginId(), ctx.actorRole());
            }
            return new Actor(null, ANONYMOUS, null);
        }
    }
}
