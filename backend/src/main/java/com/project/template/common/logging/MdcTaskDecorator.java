package com.project.template.common.logging;

import java.util.Map;

import org.slf4j.MDC;
import org.springframework.core.task.TaskDecorator;

/**
 * {@code @Async} / executor 로 작업을 넘길 때 호출 스레드의 MDC(traceId, userId)를 복사한다.
 * 이게 없으면 비동기 작업의 로그에서 traceId 가 끊겨 장애 추적이 불가능해진다.
 */
public class MdcTaskDecorator implements TaskDecorator {

    @Override
    public Runnable decorate(Runnable runnable) {
        Map<String, String> callerContext = MDC.getCopyOfContextMap();
        return () -> {
            Map<String, String> previous = MDC.getCopyOfContextMap();
            try {
                MdcUtils.restore(callerContext);
                runnable.run();
            } finally {
                MdcUtils.restore(previous);
            }
        };
    }
}
