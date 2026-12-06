package com.project.template.common.audit;

import java.time.LocalDateTime;

/** audit_log 한 행 (저장·무결성 확인용). result 는 {@link AuditResult} 이름 */
public record AuditLogEntry(
        Long id,
        LocalDateTime occurredAt,
        Long actorId,
        String actorLoginId,
        String actorRole,
        String clientIp,
        String traceId,
        String action,
        String targetType,
        String targetIds,
        Integer targetCount,
        String reason,
        String result,
        String errorCode,
        String detail,
        String prevHash,
        String hash) {

    /** 아직 저장 전 행 (id·hash 없음) */
    public static AuditLogEntry of(AuditEvent e, LocalDateTime occurredAt, String prevHash) {
        return new AuditLogEntry(null, occurredAt, e.actorId(), e.actorLoginId(), e.actorRole(), e.clientIp(),
                e.traceId(), e.action(), e.targetType(), e.targetIds(), e.targetCount(), e.reason(),
                e.result().name(), e.errorCode(), e.detail(), prevHash, null);
    }

    public AuditLogEntry withHash(String newHash) {
        return new AuditLogEntry(id, occurredAt, actorId, actorLoginId, actorRole, clientIp, traceId, action,
                targetType, targetIds, targetCount, reason, result, errorCode, detail, prevHash, newHash);
    }
}
