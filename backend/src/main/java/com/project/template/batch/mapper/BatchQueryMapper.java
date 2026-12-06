package com.project.template.batch.mapper;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Set;

import com.project.template.batch.dto.BatchDtos.BatchExecutionSearch;
import com.project.template.batch.dto.BatchDtos.BatchStepRow;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

/** 배치 실행 이력 (Spring Batch 메타 테이블 조회). SQL: resources/mapper/batch/BatchQueryMapper.xml */
@Mapper
public interface BatchQueryMapper {

    /** 실행 한 건 (파라미터 제외 - requestedBy 등은 findParams) */
    record ExecutionRecord(long id, String jobName, String status, String exitCode, LocalDateTime createTime,
                           LocalDateTime startTime, LocalDateTime endTime,
                           String exitMessage, LocalDateTime lastUpdated) {
    }

    /** 실행 파라미터 한 개 (값은 문자열 그대로) */
    record ParamRecord(long executionId, String name, String value) {
    }

    /** 최신순 (JOB_EXECUTION_ID DESC) */
    List<ExecutionRecord> search(@Param("cond") BatchExecutionSearch cond,
                                 @Param("offset") long offset,
                                 @Param("limit") int limit);

    long count(@Param("cond") BatchExecutionSearch cond);

    List<ParamRecord> findParams(@Param("executionIds") List<Long> executionIds);

    ExecutionRecord findExecution(@Param("id") long id);

    List<BatchStepRow> findSteps(@Param("id") long id);

    List<String> findJobNames();

    /** 실행 중(STARTING·STARTED·STOPPING - JobRepository#findRunningJobExecutions 와 같은 기준)인 Job 이름 */
    Set<String> findRunningJobNames();
}
