package com.project.template.common.audit.archive;

import com.project.template.batch.BatchJobRunner;
import com.project.template.common.logging.MdcUtils;
import net.javacrumbs.shedlock.spring.annotation.SchedulerLock;
import org.springframework.batch.core.job.Job;
import org.springframework.batch.core.job.parameters.JobParametersBuilder;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Component
@ConditionalOnProperty(name = "app.audit-archive.enabled", havingValue = "true")
public class AuditArchiveScheduler {

    private final BatchJobRunner runner;
    private final Job job;

    public AuditArchiveScheduler(BatchJobRunner runner, @Qualifier(AuditArchiveJobConfig.JOB_NAME) Job job) {
        this.runner = runner;
        this.job = job;
    }

    @Scheduled(cron = "${app.audit-archive.cron}", zone = "Asia/Seoul")
    @SchedulerLock(name = AuditArchiveJobConfig.JOB_NAME, lockAtMostFor = "PT2H", lockAtLeastFor = "PT1M")
    public void schedule() {
        MdcUtils.runWithNewTraceId("batch", () -> runner.run(job, new JobParametersBuilder()));
    }
}
