package com.fde.template.sample.notice.batch;

import java.util.Map;

import com.fde.template.batch.ManualBatchJob;
import com.fde.template.common.exception.BusinessException;
import com.fde.template.common.exception.CommonErrorCode;
import org.springframework.batch.core.job.Job;
import org.springframework.batch.core.job.parameters.JobParameters;
import org.springframework.batch.core.job.parameters.JobParametersBuilder;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Component;

/** [샘플 배치] 공지 보관 수동 실행: POST /api/admin/batch/notice-archive?retentionDays=365 (1~3650) */
@Component
public class NoticeArchiveManualJob implements ManualBatchJob {

    private static final long DEFAULT_RETENTION_DAYS = 365;
    private static final long MAX_RETENTION_DAYS = 3650;

    private final Job job;

    public NoticeArchiveManualJob(@Qualifier(NoticeArchiveJobConfig.JOB_NAME) Job job) {
        this.job = job;
    }

    @Override
    public String name() {
        return "notice-archive";
    }

    @Override
    public Job job() {
        return job;
    }

    @Override
    public JobParameters parameters(Map<String, String> query) {
        long retentionDays = parseRetentionDays(query.get("retentionDays"));
        return new JobParametersBuilder().addLong("retentionDays", retentionDays).toJobParameters();
    }

    private static long parseRetentionDays(String value) {
        if (value == null) {
            return DEFAULT_RETENTION_DAYS;
        }
        try {
            long days = Long.parseLong(value.strip());
            if (days >= 1 && days <= MAX_RETENTION_DAYS) {
                return days;
            }
        } catch (NumberFormatException ignored) {
            // 아래에서 400
        }
        throw new BusinessException(CommonErrorCode.INVALID_INPUT, "retentionDays 는 1~" + MAX_RETENTION_DAYS + " 사이의 정수여야 합니다.");
    }
}
