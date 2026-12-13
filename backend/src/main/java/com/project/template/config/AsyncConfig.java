package com.project.template.config;

import java.lang.reflect.Method;

import com.project.template.common.logging.MdcTaskDecorator;
import com.project.template.config.properties.AppProperties;
import lombok.extern.slf4j.Slf4j;
import org.springframework.aop.interceptor.AsyncUncaughtExceptionHandler;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.task.SimpleAsyncTaskExecutor;
import org.springframework.scheduling.annotation.AsyncConfigurer;
import org.springframework.scheduling.annotation.EnableAsync;

/**
 * 비동기 실행 설정 - Virtual Thread.
 * <ul>
 *   <li>{@code @Async}, Spring MVC 비동기, 배치 병렬 처리가 모두 이 executor 를 사용</li>
 *   <li>Virtual Thread 는 생성 비용이 거의 없으므로 pool 대신 "작업당 1 스레드" (SimpleAsyncTaskExecutor)</li>
 *   <li>MdcTaskDecorator 로 traceId 전파</li>
 *   <li>동시성 제한이 필요하면 app.async.concurrency-limit (DB 커넥션 풀 크기 이하 권장)</li>
 * </ul>
 * Java 24+ 에서 synchronized 블록의 pinning 이 해결되어(JEP 491) JDBC 드라이버와 함께 써도 안전하다.
 */
@Slf4j
@Configuration
@EnableAsync
public class AsyncConfig implements AsyncConfigurer {

    /** Boot 기본 executor 이름을 그대로 사용해 MVC/@Async 가 모두 이 bean 을 쓰게 한다 */
    @Bean(name = {"applicationTaskExecutor", "taskExecutor"})
    public SimpleAsyncTaskExecutor applicationTaskExecutor(AppProperties properties) {
        SimpleAsyncTaskExecutor executor = new SimpleAsyncTaskExecutor("vt-async-");
        executor.setVirtualThreads(true);
        executor.setTaskDecorator(new MdcTaskDecorator());
        executor.setConcurrencyLimit(properties.async().concurrencyLimit());
        executor.setTaskTerminationTimeout(30_000);   // graceful shutdown 시 실행 중 작업 대기
        return executor;
    }

    @Override
    public AsyncUncaughtExceptionHandler getAsyncUncaughtExceptionHandler() {
        return (Throwable ex, Method method, Object... params) ->
                // 인자 값(이메일·토큰 등)은 남기지 않는다 - 메서드와 인자 개수만
                log.error("[Async] uncaught exception in {}.{} paramCount={}",
                        method.getDeclaringClass().getSimpleName(), method.getName(), params.length, ex);
    }
}
