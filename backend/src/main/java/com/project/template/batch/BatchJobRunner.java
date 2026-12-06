package com.project.template.batch;

import java.time.LocalDateTime;

import com.project.template.common.exception.BusinessException;
import com.project.template.common.exception.CommonErrorCode;
import lombok.extern.slf4j.Slf4j;
import org.springframework.batch.core.BatchStatus;
import org.springframework.batch.core.job.Job;
import org.springframework.batch.core.job.JobExecution;
import org.springframework.batch.core.job.parameters.JobParameters;
import org.springframework.batch.core.job.parameters.JobParametersBuilder;
import org.springframework.batch.core.launch.JobOperator;
import org.springframework.stereotype.Component;

/**
 * 배치 실행 공통 진입점 (스케줄러 / 관리자 API 공용).
 * <p>
 * requestedAt 을 식별 파라미터로 넣어 매 실행이 새 JobInstance 가 되게 한다.
 * 같은 조건 재실행 방지가 필요하면 기준일자(baseDate)를 식별 파라미터로 쓰면 된다.
 */
@Slf4j
@Component
public class BatchJobRunner {

    private final JobOperator jobOperator;

    public BatchJobRunner(JobOperator jobOperator) {
        this.jobOperator = jobOperator;
    }

    public BatchResult run(Job job, JobParametersBuilder params) {
        JobParameters jobParameters = params
                .addLocalDateTime("requestedAt", LocalDateTime.now())
                .toJobParameters();
        long start = System.currentTimeMillis();
        try {
            log.info("[Batch] start job={} params={}", job.getName(), jobParameters);
            JobExecution execution = jobOperator.start(job, jobParameters);
            BatchStatus status = execution.getStatus();
            long elapsed = System.currentTimeMillis() - start;
            if (status == BatchStatus.FAILED) {
                log.error("[Batch] FAILED job={} executionId={} elapsed={}ms exceptions={}",
                        job.getName(), execution.getId(), elapsed, execution.getAllFailureExceptions());
            } else {
                log.info("[Batch] end job={} executionId={} status={} elapsed={}ms",
                        job.getName(), execution.getId(), status, elapsed);
            }
            return new BatchResult(job.getName(), execution.getId(), status.name(), elapsed);
        } catch (Exception e) {
            log.error("[Batch] launch failed job={}", job.getName(), e);
            throw new BusinessException(CommonErrorCode.BATCH_LAUNCH_FAILED, e);
        }
    }

    public record BatchResult(String jobName, long executionId, String status, long elapsedMs) {
    }
}
