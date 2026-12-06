package com.project.template.common.util;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;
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

        assertThat(result).hasSize(50);
        assertThat(result.getFirst()).isEqualTo("1:trace-123");
        assertThat(result.getLast()).isEqualTo("50:trace-123");
    }

    @Test
    void limitsConcurrency() {
        AtomicInteger running = new AtomicInteger();
        AtomicInteger maxObserved = new AtomicInteger();

        ParallelUtils.runConcurrently(IntStream.range(0, 40).boxed().toList(), i -> {
            int now = running.incrementAndGet();
            maxObserved.accumulateAndGet(now, Math::max);
            sleep(20);
            running.decrementAndGet();
        }, 5);

        assertThat(maxObserved.get()).isLessThanOrEqualTo(5);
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
}
