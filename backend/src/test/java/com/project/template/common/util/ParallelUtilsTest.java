package com.project.template.common.util;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Duration;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.IntStream;

import com.project.template.common.logging.MdcKeys;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.slf4j.MDC;

class ParallelUtilsTest {

    @AfterEach
    void clear() {
        MDC.clear();
    }

    @Test
    void keepsInputOrderAndPropagatesMdc() {
        MDC.put(MdcKeys.TRACE_ID, "trace-123");
        List<Integer> input = IntStream.rangeClosed(1, 50).boxed().toList();

        List<String> result = ParallelUtils.mapConcurrently(input,
                i -> i + ":" + MDC.get(MdcKeys.TRACE_ID), 8);

        assertThat(result).containsExactlyElementsOf(input.stream().map(i -> i + ":trace-123").toList());
    }

    @Test
    void limitsConcurrency() {
        AtomicInteger running = new AtomicInteger();
        AtomicInteger maxObserved = new AtomicInteger();
        AtomicInteger completed = new AtomicInteger();

        ParallelUtils.runConcurrently(IntStream.range(0, 40).boxed().toList(), i -> {
            int now = running.incrementAndGet();
            maxObserved.accumulateAndGet(now, Math::max);
            sleep(20);
            running.decrementAndGet();
            completed.incrementAndGet();
        }, 5);

        assertThat(completed.get()).isEqualTo(40);
        assertThat(maxObserved.get()).isBetween(2, 5);
    }

    @Test
    void propagatesFirstFailure() {
        assertThatThrownBy(() -> ParallelUtils.mapConcurrently(List.of(1, 2, 3), i -> {
            if (i == 2) {
                throw new IllegalArgumentException("boom");
            }
            return i;
        }, 3)).isInstanceOf(IllegalArgumentException.class).hasMessage("boom");
    }

    private static void sleep(long ms) {
        try {
            Thread.sleep(ms);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    @Test
    void failsFastWhenALaterTaskFailsWhileAnEarlierOneIsStillRunning() {
        AtomicBoolean slowTaskFinished = new AtomicBoolean();
        long start = System.nanoTime();

        assertThatThrownBy(() -> ParallelUtils.mapConcurrently(List.of(0, 1), i -> {
            if (i == 1) {
                throw new IllegalArgumentException("boom");
            }
            try {
                Thread.sleep(5_000);
                slowTaskFinished.set(true);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
            return i;
        }, 2)).isInstanceOf(IllegalArgumentException.class).hasMessage("boom");

        // 먼저 제출된 느린 작업을 기다리지 않고 바로 실패하고, 그 작업은 취소(interrupt)된다
        assertThat(Duration.ofNanos(System.nanoTime() - start)).isLessThan(Duration.ofSeconds(2));
        assertThat(slowTaskFinished).isFalse();
    }
}
