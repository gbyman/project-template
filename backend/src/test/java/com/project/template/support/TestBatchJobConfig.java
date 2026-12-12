package com.project.template.support;

import java.util.List;
import java.util.Map;

import com.project.template.batch.BatchParam;
import com.project.template.batch.ManualBatchJob;
import org.springframework.batch.core.job.Job;
import org.springframework.batch.core.job.builder.JobBuilder;
import org.springframework.batch.core.job.parameters.JobParameters;
import org.springframework.batch.core.job.parameters.JobParametersBuilder;
import org.springframework.batch.core.repository.JobRepository;
import org.springframework.batch.core.step.builder.StepBuilder;
import org.springframework.batch.infrastructure.repeat.RepeatStatus;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.transaction.PlatformTransactionManager;

/**
 * 테스트 전용 배치 "test-echo" - 배치 실행기(BatchAdminController, BatchJobRunner)를 샘플 Job 없이 검증한다.
 * 파라미터: count (양의 정수, 기본 1, 선언 방식). test-legacy 는 parameters() 직접 구현 방식
 */
@Configuration
public class TestBatchJobConfig {

    @Bean
    public Job testEchoJob(JobRepository jobRepository, PlatformTransactionManager transactionManager) {
        return new JobBuilder("testEchoJob", jobRepository)
                .start(new StepBuilder("testEchoStep", jobRepository)
                        .tasklet((contribution, context) -> RepeatStatus.FINISHED, transactionManager)
                        .build())
                .build();
    }

    @Bean
    public ManualBatchJob testEchoManualJob(Job testEchoJob) {
        return new ManualBatchJob() {
            @Override
            public String name() {
                return "test-echo";
            }

            @Override
            public Job job() {
                return testEchoJob;
            }

            @Override
            public List<BatchParam> parameterSpecs() {
                return List.of(BatchParam.longParam("count", "횟수", "", 1L, 1L, null));
            }
        };
    }

    /** 입력값을 선언하지 않고 parameters() 를 직접 구현한 기존 방식 배치 (호환 확인용) */
    @Bean
    public ManualBatchJob testLegacyManualJob(Job testEchoJob) {
        return new ManualBatchJob() {
            @Override
            public String name() {
                return "test-legacy";
            }

            @Override
            public Job job() {
                return testEchoJob;
            }

            @Override
            public JobParameters parameters(Map<String, String> query) {
                return new JobParametersBuilder().addString("legacy", query.getOrDefault("legacy", "on")).toJobParameters();
            }
        };
    }

    /** TestBatchGate 가 열릴 때까지 실행 중으로 남는 배치 - 중복 실행 409 확인용 */
    @Bean
    public Job testBlockJob(JobRepository jobRepository, PlatformTransactionManager transactionManager) {
        return new JobBuilder("testBlockJob", jobRepository)
                .start(new StepBuilder("testBlockStep", jobRepository)
                        .tasklet((contribution, context) -> {
                            TestBatchGate.await();
                            return RepeatStatus.FINISHED;
                        }, transactionManager)
                        .build())
                .build();
    }

    @Bean
    public ManualBatchJob testBlockManualJob(Job testBlockJob) {
        return manual("test-block", testBlockJob);
    }

    /** 멈춘 실행 정리 테스트 전용 (다른 테스트와 실행 중 상태를 공유하지 않도록 Job 을 따로 둔다) */
    @Bean
    public Job testRecoverJob(JobRepository jobRepository, PlatformTransactionManager transactionManager) {
        return new JobBuilder("testRecoverJob", jobRepository)
                .start(new StepBuilder("testRecoverStep", jobRepository)
                        .tasklet((contribution, context) -> RepeatStatus.FINISHED, transactionManager)
                        .build())
                .build();
    }

    @Bean
    public ManualBatchJob testRecoverManualJob(Job testRecoverJob) {
        return manual("test-recover", testRecoverJob);
    }

    /** 항상 실패하는 배치 - 실패한 실행의 감사 결과 확인용 */
    @Bean
    public Job testFailJob(JobRepository jobRepository, PlatformTransactionManager transactionManager) {
        return new JobBuilder("testFailJob", jobRepository)
                .start(new StepBuilder("testFailStep", jobRepository)
                        .tasklet((contribution, context) -> {
                            throw new IllegalStateException("의도한 실패");
                        }, transactionManager)
                        .build())
                .build();
    }

    @Bean
    public ManualBatchJob testFailManualJob(Job testFailJob) {
        return manual("test-fail", testFailJob);
    }

    private static ManualBatchJob manual(String name, Job job) {
        return new ManualBatchJob() {
            @Override
            public String name() {
                return name;
            }

            @Override
            public Job job() {
                return job;
            }
        };
    }
}
