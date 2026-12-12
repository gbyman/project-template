package com.project.template.common.util;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorCompletionService;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.Semaphore;
import java.util.function.Function;

import com.project.template.common.logging.MdcUtils;
import org.slf4j.MDC;

/**
 * Virtual Thread 기반 병렬 처리 유틸.
 * <p>
 * 용도: 외부 API N건 동시 호출, 파일 N개 병렬 변환, 독립적인 조회 여러 개를 동시에 실행 등
 * I/O 대기가 긴 작업. (CPU 연산 위주 작업은 parallelStream / ForkJoinPool 이 낫다)
 *
 * <pre>
 * // 최대 10개 동시 호출, 입력 순서대로 결과 반환, 하나라도 실패하면 나머지 취소 후 예외
 * List&lt;Result&gt; results = ParallelUtils.mapConcurrently(ids, externalClient::fetch, 10);
 * </pre>
 *
 * <ul>
 *   <li>호출 스레드의 MDC(traceId)를 각 작업에 복사 → 병렬 작업 로그도 같은 traceId</li>
 *   <li>maxConcurrency 로 동시 실행 수 제한 → 외부 API rate limit / DB 커넥션 풀 고갈 방지</li>
 *   <li>⚠ 작업 안에서 DB 를 쓰면 각 작업은 별도 트랜잭션이다 (호출자 @Transactional 에 참여하지 않음)</li>
 * </ul>
 * Java 25 의 StructuredTaskScope 는 아직 preview 라 템플릿에서는 사용하지 않는다.
 */
public final class ParallelUtils {

    private ParallelUtils() {
    }

    public static <T, R> List<R> mapConcurrently(Collection<T> items, Function<T, R> task, int maxConcurrency) {
        if (items == null || items.isEmpty()) {
            return List.of();
        }
        if (maxConcurrency < 1) {
            throw new IllegalArgumentException("maxConcurrency must be >= 1");
        }
        Map<String, String> callerMdc = MDC.getCopyOfContextMap();
        Semaphore permits = new Semaphore(maxConcurrency);

        try (ExecutorService executor = Executors.newVirtualThreadPerTaskExecutor()) {
            ExecutorCompletionService<R> completion = new ExecutorCompletionService<>(executor);
            List<Future<R>> futures = new ArrayList<>(items.size());
            for (T item : items) {
                futures.add(completion.submit(() -> {
                    MdcUtils.restore(callerMdc);
                    permits.acquire();
                    try {
                        return task.apply(item);
                    } finally {
                        permits.release();
                        MDC.clear();
                    }
                }));
            }
            return collect(futures, completion);
        }
    }

    /** 반환값이 필요 없는 병렬 실행 */
    public static <T> void runConcurrently(Collection<T> items, java.util.function.Consumer<T> task, int maxConcurrency) {
        mapConcurrently(items, item -> {
            task.accept(item);
            return Boolean.TRUE;
        }, maxConcurrency);
    }

    /** 끝나는 순서대로 확인한다 - 하나라도 실패하면 앞서 제출된 느린 작업을 기다리지 않고 나머지를 취소한다. 결과는 입력 순서 */
    private static <R> List<R> collect(List<Future<R>> futures, ExecutorCompletionService<R> completion) {
        try {
            for (int i = 0; i < futures.size(); i++) {
                completion.take().get();
            }
            return futures.stream().map(Future::resultNow).toList();
        } catch (ExecutionException e) {
            futures.forEach(f -> f.cancel(true));
            Throwable cause = e.getCause();
            if (cause instanceof RuntimeException re) {
                throw re;
            }
            throw new IllegalStateException("병렬 작업 실패", cause);
        } catch (InterruptedException e) {
            futures.forEach(f -> f.cancel(true));
            Thread.currentThread().interrupt();
            throw new IllegalStateException("병렬 작업이 중단되었습니다", e);
        }
    }
}
