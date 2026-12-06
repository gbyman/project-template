package com.project.template.common.logging;

import java.util.Map;
import java.util.UUID;
import java.util.function.Supplier;

import org.slf4j.MDC;

/**
 * MDC 헬퍼.
 * <ul>
 *   <li>스케줄러/배치처럼 HTTP 요청이 없는 곳에서 traceId 를 새로 만들어 로그를 묶을 때</li>
 *   <li>다른 스레드로 MDC 를 복사할 때 (MdcTaskDecorator, ParallelUtils 에서 사용)</li>
 * </ul>
 */
public final class MdcUtils {

    private MdcUtils() {
    }

    /** 현재 요청·작업의 traceId (없으면 null) */
    public static String currentTraceId() {
        return MDC.get(MdcKeys.TRACE_ID);
    }

    public static String newTraceId() {
        return UUID.randomUUID().toString().replace("-", "").substring(0, 16);
    }

    /** prefix 를 붙인 새 traceId 로 작업 실행 (예: "batch-3f2a...") 후 이전 MDC 복원 */
    public static void runWithNewTraceId(String prefix, Runnable task) {
        callWithNewTraceId(prefix, () -> {
            task.run();
            return null;
        });
    }

    public static <T> T callWithNewTraceId(String prefix, Supplier<T> task) {
        Map<String, String> previous = MDC.getCopyOfContextMap();
        try {
            MDC.put(MdcKeys.TRACE_ID, prefix + "-" + newTraceId());
            return task.get();
        } finally {
            restore(previous);
        }
    }

    /** 캡처해 둔 MDC 로 작업 실행 후 이전 MDC 복원 (컨테이너 콜백처럼 요청 필터 밖에서 도는 코드용) */
    public static void runWith(Map<String, String> contextMap, Runnable task) {
        Map<String, String> previous = MDC.getCopyOfContextMap();
        try {
            restore(contextMap);
            task.run();
        } finally {
            restore(previous);
        }
    }

    /** 다른 스레드에서 호출: 캡처해 둔 MDC 를 적용 */
    public static void restore(Map<String, String> contextMap) {
        if (contextMap == null || contextMap.isEmpty()) {
            MDC.clear();
        } else {
            MDC.setContextMap(contextMap);
        }
    }
}
