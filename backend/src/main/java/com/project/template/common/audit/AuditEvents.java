package com.project.template.common.audit;

import com.project.template.common.logging.MdcKeys;
import com.project.template.security.SecurityUtils;
import jakarta.servlet.http.HttpServletRequest;
import org.slf4j.MDC;

/**
 * 웹 요청에서 감사 이벤트 만들기 - 행위자는 로그인 토큰 → {@link AuditContext#actor} → {@code anonymous} 순.
 * IP 는 {@code getRemoteAddr()} (server.forward-headers-strategy=framework 이면 프록시 뒤 실제 접속 IP).
 */
public final class AuditEvents {

    public static final String ANONYMOUS = "anonymous";

    private AuditEvents() {
    }

    public static AuditEvent fromRequest(HttpServletRequest request, AuditContext ctx, String action,
                                         String targetType, String targetIds, Integer targetCount, String reason,
                                         AuditResult result, String errorCode, String detail) {
        Long actorId;
        String actorLoginId;
        String actorRole;
        var loginId = SecurityUtils.currentLoginId();
        if (loginId.isPresent()) {
            actorId = SecurityUtils.currentUserId().orElse(null);
            actorLoginId = loginId.get();
            actorRole = SecurityUtils.currentRole().orElse(null);
        } else if (ctx != null && ctx.actorLoginId() != null) {
            actorId = ctx.actorId();
            actorLoginId = ctx.actorLoginId();
            actorRole = ctx.actorRole();
        } else {
            actorId = null;
            actorLoginId = ANONYMOUS;
            actorRole = null;
        }
        return new AuditEvent(actorId, actorLoginId, actorRole, request.getRemoteAddr(), MDC.get(MdcKeys.TRACE_ID),
                action, targetType, targetIds, targetCount, reason, result, errorCode, detail);
    }
}
