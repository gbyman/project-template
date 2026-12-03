package com.fde.template.support;

import java.util.Map;

import com.fde.template.batch.ManualBatchJob;
import com.fde.template.common.exception.BusinessException;
import com.fde.template.common.exception.CommonErrorCode;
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
 * 파라미터: count (양의 정수, 기본 1)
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
            public JobParameters parameters(Map<String, String> query) {
                long count;
                try {
                    count = Long.parseLong(query.getOrDefault("count", "1"));
                } catch (NumberFormatException e) {
                    throw new BusinessException(CommonErrorCode.INVALID_INPUT, "count 는 정수여야 합니다.");
                }
                if (count < 1) {
                    throw new BusinessException(CommonErrorCode.INVALID_INPUT, "count 는 1 이상이어야 합니다.");
                }
                return new JobParametersBuilder().addLong("count", count).toJobParameters();
            }
        };
    }
}
