package com.fde.template.common.api;

import com.fde.template.config.properties.AppProperties;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.core.task.TaskExecutor;
import org.springframework.stereotype.Component;

/** {@link SseStream#stream} 이 static 으로 쓸 executor(가상 스레드, MDC 전파)와 설정을 주입 */
@Component
class SseStreamInitializer {

    SseStreamInitializer(@Qualifier("applicationTaskExecutor") TaskExecutor executor, AppProperties properties) {
        SseStream.configure(executor, properties.stream());
    }
}
