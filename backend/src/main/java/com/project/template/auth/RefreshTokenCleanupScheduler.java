package com.project.template.auth;

import com.project.template.common.logging.MdcUtils;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import net.javacrumbs.shedlock.spring.annotation.SchedulerLock;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/** 단순 정기 작업 예시: @Scheduled + ShedLock (Spring Batch 까지 필요 없는 작업) */
@Slf4j
@Component
@RequiredArgsConstructor
public class RefreshTokenCleanupScheduler {

    private final AuthService authService;

    @Scheduled(cron = "${app.batch.refresh-token-cleanup.cron}", zone = "Asia/Seoul")
    @SchedulerLock(name = "refreshTokenCleanup", lockAtMostFor = "PT10M", lockAtLeastFor = "PT1M")
    public void cleanup() {
        MdcUtils.runWithNewTraceId("sched", () -> {
            int deleted = authService.deleteExpiredRefreshTokens();
            log.info("[Scheduler] expired refresh tokens deleted={}", deleted);
        });
    }
}
