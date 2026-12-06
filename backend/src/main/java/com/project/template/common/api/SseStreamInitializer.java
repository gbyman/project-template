package com.project.template.common.api;

import com.project.template.common.logging.MdcTaskDecorator;
import com.project.template.config.properties.AppProperties;
import org.springframework.core.task.SimpleAsyncTaskExecutor;
import org.springframework.stereotype.Component;

/** {@link SseStream#stream} 이 static 으로 쓸 executor 와 설정을 주입 */
@Component
class SseStreamInitializer {

    SseStreamInitializer(AppProperties properties) {
        SseStream.configure(streamExecutor(), properties.stream());
    }

    /**
     * 스트림 전용 가상 스레드 executor (MDC 전파).
     * 공용 applicationTaskExecutor 의 동시 실행 제한(app.async.concurrency-limit, DB 풀 크기 기준)을 쓰지 않는다:
     * 스트림은 DB 를 쓰지 않고 수 분간 열려 있어, 그 permit 을 잡으면 @Async 작업과 다음 요청이 막힌다.
     */
    private static SimpleAsyncTaskExecutor streamExecutor() {
        SimpleAsyncTaskExecutor executor = new SimpleAsyncTaskExecutor("vt-sse-");
        executor.setVirtualThreads(true);
        executor.setTaskDecorator(new MdcTaskDecorator());
        return executor;
    }
}
