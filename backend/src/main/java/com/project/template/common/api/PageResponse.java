package com.project.template.common.api;

import static io.swagger.v3.oas.annotations.media.Schema.RequiredMode.REQUIRED;

import java.util.List;
import java.util.function.Function;
import java.util.function.LongSupplier;

import io.swagger.v3.oas.annotations.media.Schema;
import org.springframework.data.domain.Page;

/**
 * 페이지 응답. JPA {@link Page} 와 MyBatis(목록 + count) 양쪽에서 같은 형태로 반환한다.
 * page 는 0-based.
 */
public record PageResponse<T>(
        @Schema(requiredMode = REQUIRED) List<T> content,
        @Schema(requiredMode = REQUIRED) int page,
        @Schema(requiredMode = REQUIRED) int size,
        @Schema(requiredMode = REQUIRED) long totalElements,
        @Schema(requiredMode = REQUIRED) int totalPages) {

    public static <T> PageResponse<T> from(Page<T> page) {
        return new PageResponse<>(page.getContent(), page.getNumber(), page.getSize(),
                page.getTotalElements(), page.getTotalPages());
    }

    public static <E, T> PageResponse<T> from(Page<E> page, Function<E, T> mapper) {
        return new PageResponse<>(page.getContent().stream().map(mapper).toList(), page.getNumber(),
                page.getSize(), page.getTotalElements(), page.getTotalPages());
    }

    /**
     * MyBatis 목록 + count 쿼리. 페이지가 덜 찼으면(마지막 페이지) 전체 건수를 계산할 수 있으므로 count 쿼리를 건너뛴다.
     * <pre>return PageResponse.of(rows, page, () -> mapper.count(cond));</pre>
     */
    public static <T> PageResponse<T> of(List<T> content, PageQuery query, LongSupplier count) {
        boolean lastPage = content.size() < query.size() && (!content.isEmpty() || query.offset() == 0);
        return of(content, query, lastPage ? query.offset() + content.size() : count.getAsLong());
    }

    /** MyBatis 처럼 목록과 전체 건수를 따로 조회한 경우 */
    public static <T> PageResponse<T> of(List<T> content, PageQuery query, long totalElements) {
        int totalPages = query.size() == 0 ? 0 : (int) Math.ceil((double) totalElements / query.size());
        return new PageResponse<>(content, query.page(), query.size(), totalElements, totalPages);
    }
}
