package com.project.template.common.api;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import org.junit.jupiter.api.Test;

/** 페이지가 덜 차면 전체 건수를 계산하고 count 쿼리를 건너뛴다 */
class PageResponseTest {

    private final AtomicInteger counted = new AtomicInteger();

    private long count() {
        counted.incrementAndGet();
        return 99;
    }

    @Test
    void partialPage_computesTotalWithoutCounting() {
        PageResponse<String> res = PageResponse.of(List.of("a", "b"), PageQuery.of(2, 10), this::count);

        assertThat(res.totalElements()).isEqualTo(22);
        assertThat(res.totalPages()).isEqualTo(3);
        assertThat(counted).hasValue(0);
    }

    @Test
    void emptyFirstPage_isZeroWithoutCounting() {
        assertThat(PageResponse.of(List.of(), PageQuery.of(0, 10), this::count).totalElements()).isZero();
        assertThat(counted).hasValue(0);
    }

    @Test
    void fullPageOrEmptyPageBeyondTheEnd_counts() {
        assertThat(PageResponse.of(List.of("a", "b"), PageQuery.of(0, 2), this::count).totalElements()).isEqualTo(99);
        assertThat(PageResponse.of(List.of(), PageQuery.of(5, 10), this::count).totalElements()).isEqualTo(99);
        assertThat(counted).hasValue(2);
    }
}
