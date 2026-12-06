package com.project.template.support;

import java.util.function.BiConsumer;
import java.util.function.Consumer;

import com.project.template.common.logging.MdcKeys;
import com.project.template.security.SecurityUtils;
import org.slf4j.MDC;
import org.springframework.stereotype.Component;

/**
 * 테스트 전용 스트림 엔드포인트(POST /api/test/stream)의 동작 - 테스트가 {@link #behavior} 로 정한다.
 * 스트림 작업 스레드에서 본 traceId / 로그인 사용자를 기록한다.
 */
@Component
public class TestStreamScript {

    public volatile BiConsumer<String, Consumer<String>> behavior;
    public volatile boolean called;
    public volatile String seenTraceId;
    public volatile String seenLoginId;

    public TestStreamScript() {
        reset();
    }

    /** 기본: 아무 조각도 보내지 않고 끝난다 (done 만) */
    public void reset() {
        behavior = (prompt, onDelta) -> { };
        called = false;
        seenTraceId = null;
        seenLoginId = null;
    }

    public void run(String prompt, Consumer<String> onDelta) {
        called = true;
        seenTraceId = MDC.get(MdcKeys.TRACE_ID);
        seenLoginId = SecurityUtils.currentLoginId().orElse(null);
        behavior.accept(prompt, onDelta);
    }
}
