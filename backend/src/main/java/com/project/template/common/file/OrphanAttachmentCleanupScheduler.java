package com.project.template.common.file;

import com.project.template.common.logging.MdcUtils;
import com.project.template.config.properties.AppProperties;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import net.javacrumbs.shedlock.spring.annotation.SchedulerLock;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/** 업로드 후 업무 엔티티에 연결되지 않고 남은 임시(TEMP) 첨부파일 정기 정리 */
@Slf4j
@Component
@RequiredArgsConstructor
public class OrphanAttachmentCleanupScheduler {

    private final AttachmentCleanupService cleanupService;
    private final AppProperties properties;

    @Scheduled(cron = "${app.batch.orphan-attachment-cleanup.cron}", zone = "Asia/Seoul")
    @SchedulerLock(name = "orphanAttachmentCleanup", lockAtMostFor = "PT10M", lockAtLeastFor = "PT1M")
    public void cleanup() {
        MdcUtils.runWithNewTraceId("sched", () -> {
            int deleted = cleanupService.cleanupOrphans(properties.file().orphanRetention());
            log.info("[Scheduler] orphan temp attachments deleted={}", deleted);
        });
    }
}
