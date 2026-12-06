package com.project.template.common.audit;

/**
 * 감사 기록 한 건의 내용 (일시·해시는 {@link AuditLogWriter} 가 붙인다).
 * 대상(targetIds)은 식별자만 넣는다 - 이름·연락처 같은 개인정보 값은 넣지 않는다.
 */
public record AuditEvent(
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
        AuditResult result,
        String errorCode,
        String detail) {

    /** 운영 명령(create-admin 등) 행위자 */
    public static final String COMMAND_ACTOR = "command";

    /** 운영 명령 - 웹 요청이 아니므로 IP·traceId 가 없다 */
    public static AuditEvent command(String command, String loginId, AuditResult result) {
        return new AuditEvent(null, COMMAND_ACTOR, null, null, null, AuditActions.ADMIN_COMMAND, "USER", loginId,
                null, null, result, null, command);
    }
}
