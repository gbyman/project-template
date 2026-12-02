package com.fde.template.batch.notice;

import com.fde.template.batch.AppBatchProperties;
import com.fde.template.batch.BatchJobRunner;
import com.fde.template.common.logging.MdcUtils;
import net.javacrumbs.shedlock.spring.annotation.SchedulerLock;
import org.springframework.batch.core.job.Job;
import org.springframework.batch.core.job.parameters.JobParametersBuilder;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * 배치 스케줄 트리거. 여러 Pod 에서 동시에 떠도 ShedLock 으로 1곳에서만 실행.
 * cron 은 app.batch.notice-archive.cron (환경변수 BATCH_NOTICE_ARCHIVE_CRON)
 */
@Component
public class NoticeArchiveScheduler {

    private final BatchJobRunner runner;
    private final Job noticeArchiveJob;
    private final AppBatchProperties.NoticeArchive props;

    public NoticeArchiveScheduler(BatchJobRunner runner,
                                  @Qualifier("noticeArchiveJob") Job noticeArchiveJob,
                                  AppBatchProperties batchProperties) {
        this.runner = runner;
        this.noticeArchiveJob = noticeArchiveJob;
        this.props = batchProperties.noticeArchive();
    }

    @Scheduled(cron = "${app.batch.notice-archive.cron}", zone = "Asia/Seoul")
    @SchedulerLock(name = NoticeArchiveJobConfig.JOB_NAME, lockAtMostFor = "PT2H", lockAtLeastFor = "PT1M")
    public void schedule() {
        MdcUtils.runWithNewTraceId("batch", () -> runner.run(noticeArchiveJob,
                new JobParametersBuilder().addLong("retentionDays", (long) props.retentionDays())));
    }
}
