package com.project.template.sample.notice.dto;

import java.time.LocalDate;
import java.time.LocalDateTime;

import com.project.template.common.util.DateTimeUtils;
import com.project.template.sample.notice.domain.Notice;
import com.project.template.sample.notice.domain.NoticeCategory;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import org.springframework.format.annotation.DateTimeFormat;

/**
 * Notice DTO 모음. 도메인별로 한 파일에 record 로 모아두면 찾기 쉽다.
 * 엔티티를 API 응답으로 직접 노출하지 않는다.
 */
public final class NoticeDtos {

    private NoticeDtos() {
    }

    // ---------------- Request ----------------

    public record NoticeCreateRequest(
            @NotBlank @Size(max = 200) String title,
            @NotBlank @Size(max = 20_000) String content,
            @NotNull NoticeCategory category,
            boolean pinned) {
    }

    public record NoticeUpdateRequest(
            @NotBlank @Size(max = 200) String title,
            @NotBlank @Size(max = 20_000) String content,
            @NotNull NoticeCategory category,
            boolean pinned) {
    }

    /** 목록 검색 조건 (query string). MyBatis 동적 SQL 파라미터로 그대로 사용. 기간은 [from, toExclusive) */
    public record NoticeSearchCondition(
            @Size(max = 100) String keyword,
            NoticeCategory category,
            @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate toExclusive) {

        /** created_at(TIMESTAMP) 비교용 [from 0시, toExclusive 0시) */
        public LocalDateTime fromDateTime() {
            return DateTimeUtils.startOfDay(from);
        }

        public LocalDateTime toExclusiveDateTime() {
            return DateTimeUtils.startOfDay(toExclusive);
        }
    }

    // ---------------- Response ----------------

    /** 목록 행 (MyBatis 조회 결과) */
    public record NoticeRow(
            Long id,
            String title,
            String category,
            boolean pinned,
            long viewCount,
            String createdBy,
            LocalDateTime createdAt) {
    }

    public record NoticeDetail(
            Long id,
            String title,
            String content,
            NoticeCategory category,
            boolean pinned,
            long viewCount,
            String createdBy,
            LocalDateTime createdAt,
            String updatedBy,
            LocalDateTime updatedAt) {

        public static NoticeDetail from(Notice n) {
            return new NoticeDetail(n.getId(), n.getTitle(), n.getContent(), n.getCategory(), n.isPinned(),
                    n.getViewCount(), n.getCreatedBy(), n.getCreatedAt(), n.getUpdatedBy(), n.getUpdatedAt());
        }
    }

    public record NoticeCategoryStat(String category, long total, long pinnedCount, long totalViews) {
    }
}
