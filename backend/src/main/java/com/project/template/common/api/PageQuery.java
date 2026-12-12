package com.project.template.common.api;

import java.util.Set;

import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;

/**
 * 목록 조회 공통 파라미터 ({@code ?page=0&size=20&sort=createdAt&direction=DESC}).
 * <p>
 * MyBatis 에서 정렬 컬럼을 ${} 로 넣으면 SQL Injection 위험이 있으므로
 * {@link #safeSort(Set, String)} 로 허용 목록(whitelist) 검증 후 사용한다.
 */
public record PageQuery(Integer page, Integer size, String sort, String direction) {

    private static final int DEFAULT_SIZE = 20;
    public static final int MAX_SIZE = 1000;
    /** 깊은 페이징(과도한 OFFSET 스캔) DoS 방지 상한 */
    public static final int MAX_PAGE = 10_000;
    public static final long MAX_OFFSET = 1_000_000L;

    public PageQuery {
        size = (size == null || size <= 0) ? DEFAULT_SIZE : Math.min(size, MAX_SIZE);
        int maxPageForSize = Math.min(MAX_PAGE, (int) (MAX_OFFSET / size));
        page = (page == null || page < 0) ? 0 : Math.min(page, maxPageForSize);
        direction = "ASC".equalsIgnoreCase(direction) ? "ASC" : "DESC";
    }

    public static PageQuery of(int page, int size) {
        return new PageQuery(page, size, null, null);
    }

    public long offset() {
        return (long) page * size;
    }

    public boolean asc() {
        return "ASC".equals(direction);
    }

    /** 허용된 정렬 키만 통과시키고, 아니면 기본값 반환 */
    public String safeSort(Set<String> allowed, String defaultSort) {
        return (sort != null && allowed.contains(sort)) ? sort : defaultSort;
    }

    /** JPA 용 Pageable 변환 */
    public Pageable toPageable(Set<String> allowedSorts, String defaultSort) {
        String sortKey = safeSort(allowedSorts, defaultSort);
        return PageRequest.of(page, size, asc() ? Sort.by(sortKey).ascending() : Sort.by(sortKey).descending());
    }
}
