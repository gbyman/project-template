package com.project.template.batch;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.concurrent.atomic.AtomicReference;

import javax.sql.DataSource;

import com.project.template.common.exception.BusinessException;
import com.project.template.common.util.DateTimeUtils;
import io.micrometer.observation.ObservationRegistry;
import lombok.extern.slf4j.Slf4j;
import org.springframework.batch.core.BatchStatus;
import org.springframework.batch.core.ExitStatus;
import org.springframework.batch.core.job.Job;
import org.springframework.batch.core.job.JobExecution;
import org.springframework.batch.core.job.parameters.JobParameters;
import org.springframework.batch.core.job.parameters.JobParametersBuilder;
import org.springframework.batch.core.launch.support.TaskExecutorJobOperator;
import org.springframework.batch.core.repository.JobRepository;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.core.task.AsyncTaskExecutor;
import org.springframework.core.task.TaskRejectedException;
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

    private final DataSource dataSource;
    private final JobRepository jobRepository;
    private final ObservationRegistry observationRegistry;
    private final AsyncTaskExecutor taskExecutor;

    public BatchJobRunner(DataSource dataSource, JobRepository jobRepository, ObservationRegistry observationRegistry,
                          @Qualifier("applicationTaskExecutor") AsyncTaskExecutor taskExecutor) {
        this.dataSource = dataSource;
        this.jobRepository = jobRepository;
        this.observationRegistry = observationRegistry;
        this.taskExecutor = taskExecutor;
    }

    public BatchResult run(Job job, JobParametersBuilder params) {
        return execute(job, register(job, params));
    }

    public void runAsync(Job job, JobParametersBuilder params) {
        Launch launch = register(job, params);
        try {
            taskExecutor.execute(() -> execute(job, launch));
        } catch (TaskRejectedException e) {
            JobExecution execution = launch.execution();
            execution.setStatus(BatchStatus.FAILED);
            execution.setExitStatus(ExitStatus.FAILED.addExitDescription(e));
            execution.setEndTime(DateTimeUtils.now());
            jobRepository.update(execution);
            throw launchFailed(job, e);
        }
    }

    /**
     * DB 락으로 같은 Job 이름의 등록을 직렬화한다.
     * Spring Batch 가 별도 트랜잭션에서 STARTING 실행을 커밋한 뒤 락을 놓고, 작업 본문을 실행하거나 제출한다.
     */
    private Launch register(Job job, JobParametersBuilder params) {
        JobParameters jobParameters = params
                .addLocalDateTime(BatchParams.REQUESTED_AT, DateTimeUtils.now())
                .toJobParameters();
        AtomicReference<Runnable> task = new AtomicReference<>();
        TaskExecutorJobOperator operator = new TaskExecutorJobOperator();
        operator.setJobRepository(jobRepository);
        operator.setObservationRegistry(observationRegistry);
        operator.setTaskExecutor(task::set);

        try (Connection connection = dataSource.getConnection()) {
            connection.setAutoCommit(false);
            boolean mysql = "MySQL".equals(connection.getMetaData().getDatabaseProductName());
            boolean locked = false;
            try {
                locked = launchLock(connection, job.getName(), mysql
                        ? "SELECT GET_LOCK(SHA2(CONCAT(DATABASE(), ':', ?), 256), 0)"
                        : "SELECT pg_try_advisory_xact_lock(hashtextextended(?, 0))");
                if (!locked || !jobRepository.findRunningJobExecutions(job.getName()).isEmpty()) {
                    throw new BusinessException(BatchErrorCode.ALREADY_RUNNING);
                }
                JobExecution execution = operator.start(job, jobParameters);
                return new Launch(execution, task.get());
            } finally {
                try {
                    connection.rollback();
                } finally {
                    if (mysql && locked) {
                        launchLock(connection, job.getName(), "SELECT RELEASE_LOCK(SHA2(CONCAT(DATABASE(), ':', ?), 256))");
                    }
                }
            }
        } catch (BusinessException e) {
            throw e;
        } catch (Exception e) {
            throw launchFailed(job, e);
        }
    }

    private static boolean launchLock(Connection connection, String jobName, String sql) throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement(sql)) {
            statement.setString(1, "batch-job:" + jobName);
            try (ResultSet result = statement.executeQuery()) {
                result.next();
                return result.getBoolean(1);
            }
        }
    }

    private BatchResult execute(Job job, Launch launch) {
        JobExecution execution = launch.execution();
        long start = System.currentTimeMillis();
        try {
            log.info("[Batch] start job={} params={}", job.getName(), execution.getJobParameters());
            launch.task().run();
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
            throw launchFailed(job, e);
        }
    }

    private BusinessException launchFailed(Job job, Exception e) {
        log.error("[Batch] launch failed job={}", job.getName(), e);
        return new BusinessException(BatchErrorCode.LAUNCH_FAILED, e);
    }

    private record Launch(JobExecution execution, Runnable task) {
    }

    public record BatchResult(String jobName, long executionId, String status, long elapsedMs) {
    }
}
