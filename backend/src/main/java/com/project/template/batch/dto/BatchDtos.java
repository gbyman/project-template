package com.project.template.batch.dto;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

import com.project.template.batch.BatchParam;
import com.project.template.common.util.DateTimeUtils;
import org.springframework.batch.core.BatchStatus;
import org.springframework.format.annotation.DateTimeFormat;

/** 배치 관리 DTO */
public final class BatchDtos {

    private BatchDtos() {
    }

    /** 실행 가능한 배치 (ManualBatchJob). jobName 은 Spring Batch Job 이름 (이력의 배치 이름) */
    public record BatchJobInfo(
            String name,
            String label,
            String description,
            String jobName,
            List<BatchParam> parameters,
            boolean running) {
    }

    /** 이력 검색 조건 (query string). 기간은 CREATE_TIME 기준 [from, toExclusive) */
    public record BatchExecutionSearch(
            String jobName,
            BatchStatus status,
            @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate toExclusive) {

        /** CREATE_TIME(TIMESTAMP) 비교용 [from 0시, toExclusive 0시) */
        public LocalDateTime fromDateTime() {
            return DateTimeUtils.startOfDay(from);
        }

        public LocalDateTime toExclusiveDateTime() {
            return DateTimeUtils.startOfDay(toExclusive);
        }
    }

    /**
     * 이력 행. manualName 은 jobName 이 등록된 ManualBatchJob 이면 그 이름(다시 실행 가능), requestedBy 는 수동 실행자(정기 실행은 null),
     * parameters 는 requestedAt·requestedBy 를 뺀 실행 값(문자열), elapsedMs 는 시작·끝이 모두 있을 때만
     */
    public record BatchExecutionRow(
            long id,
            String jobName,
            String manualName,
            String status,
            String exitCode,
            LocalDateTime createTime,
            LocalDateTime startTime,
            LocalDateTime endTime,
            Long elapsedMs,
            String requestedBy,
            Map<String, String> parameters) {
    }

    /** 단계별 결과. skipCount = 읽기·처리·쓰기 건너뜀 합 */
    public record BatchStepRow(
            String name,
            String status,
            long readCount,
            long writeCount,
            long filterCount,
            long skipCount,
            long commitCount,
            long rollbackCount,
            LocalDateTime startTime,
            LocalDateTime endTime,
            String exitMessage) {
    }

    /** 실행 상세. lastUpdated = 실행·단계 LAST_UPDATED 중 최신 (멈춘 실행 판단 근거) */
    public record BatchExecutionDetail(
            BatchExecutionRow execution,
            String exitMessage,
            LocalDateTime lastUpdated,
            List<BatchStepRow> steps) {
    }
}
