package com.project.template.common.logging;

public final class MdcKeys {

    /** 요청 단위 추적 ID. FE → BE(X-Trace-Id) → 로그 → 응답(traceId) 까지 이어진다. */
    public static final String TRACE_ID = "traceId";
    /** 인증된 사용자 loginId */
    public static final String USER_ID = "userId";
    /**
     * 같은 loginId 를 요청 속성으로도 둔다 - 보안 체인 바깥의 요청 로그 필터는 MDC 가 이미 지워진 뒤에 기록하므로
     * 이 속성에서 다시 읽는다 (UserMdcFilter → RequestLoggingFilter)
     */
    public static final String USER_ID_ATTRIBUTE = MdcKeys.class.getName() + ".userId";

    public static final String TRACE_ID_HEADER = "X-Trace-Id";

    private MdcKeys() {
    }
}
