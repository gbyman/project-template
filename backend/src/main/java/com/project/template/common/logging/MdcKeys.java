package com.project.template.common.logging;

public final class MdcKeys {

    /** 요청 단위 추적 ID. FE → BE(X-Trace-Id) → 로그 → 응답(traceId) 까지 이어진다. */
    public static final String TRACE_ID = "traceId";
    /** 인증된 사용자 loginId */
    public static final String USER_ID = "userId";

    public static final String TRACE_ID_HEADER = "X-Trace-Id";

    private MdcKeys() {
    }
}
