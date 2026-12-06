package com.project.template.common.audit;

/**
 * 감사 행위 코드 ({@code @AuditLog(action = ...)}). 고객사 도메인은 자기 코드를 문자열 상수로 추가한다.
 * 화면 라벨은 frontend features/audit-log/types.ts 의 AUDIT_ACTION_LABEL.
 */
public final class AuditActions {

    public static final String LOGIN = "LOGIN";
    public static final String LOGOUT = "LOGOUT";
    public static final String PASSWORD_CHANGE = "PASSWORD_CHANGE";
    public static final String USER_CREATE = "USER_CREATE";
    public static final String USER_PASSWORD_RESET = "USER_PASSWORD_RESET";
    public static final String USER_DISABLE = "USER_DISABLE";
    public static final String USER_ENABLE = "USER_ENABLE";
    public static final String USER_UNLOCK = "USER_UNLOCK";
    public static final String USER_ROLE_CHANGE = "USER_ROLE_CHANGE";
    /** 개인정보 조회 (목록·상세에 이름·연락처 등이 보이는 API) */
    public static final String PERSONAL_DATA_VIEW = "PERSONAL_DATA_VIEW";
    /** 개인정보 다운로드 (엑셀 등) - 사유 필수({@code requireReason = true}) */
    public static final String PERSONAL_DATA_DOWNLOAD = "PERSONAL_DATA_DOWNLOAD";
    public static final String FILE_DOWNLOAD = "FILE_DOWNLOAD";
    public static final String BATCH_RUN = "BATCH_RUN";
    public static final String BATCH_RECOVER = "BATCH_RECOVER";
    public static final String AUDIT_LOG_VIEW = "AUDIT_LOG_VIEW";
    public static final String AUDIT_LOG_VERIFY = "AUDIT_LOG_VERIFY";
    /** 운영 명령 (create-admin, reset-admin-password) */
    public static final String ADMIN_COMMAND = "ADMIN_COMMAND";
    /** 인증된 사용자가 권한 없는 URL 호출 (Spring Security 단계 403) */
    public static final String ACCESS_DENIED = "ACCESS_DENIED";

    private AuditActions() {
    }
}
