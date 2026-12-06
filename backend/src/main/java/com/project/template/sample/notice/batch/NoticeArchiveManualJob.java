package com.project.template.sample.notice.batch;

import java.util.List;

import com.project.template.batch.BatchParam;
import com.project.template.batch.ManualBatchJob;
import org.springframework.batch.core.job.Job;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Component;

/** [샘플 배치] 공지 보관 수동 실행: 관리자 화면 '배치 관리' 또는 POST /api/admin/batch/notice-archive?retentionDays=365 (1~3650) */
@Component
public class NoticeArchiveManualJob implements ManualBatchJob {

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
    public String label() {
        return "공지 보관";
    }

    @Override
    public String description() {
        return "보관 기간이 지난 공지를 보관 처리합니다.";
    }

    @Override
    public List<BatchParam> parameterSpecs() {
        return List.of(BatchParam.longParam("retentionDays", "보관 기간(일)",
                "이 기간보다 오래된 공지를 보관합니다.", 365L, 1L, 3650L));
    }
}
