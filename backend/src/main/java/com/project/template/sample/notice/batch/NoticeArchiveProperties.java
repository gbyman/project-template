package com.project.template.sample.notice.batch;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/** [샘플 배치] {@code app.batch.notice-archive.*} - cron 은 환경변수로 고객사별 조정 */
@ConfigurationProperties("app.batch.notice-archive")
public record NoticeArchiveProperties(
        @DefaultValue("0 0 3 * * *") String cron,
        @DefaultValue("365") int retentionDays,
        @DefaultValue("100") int chunkSize,
        /* 청크 내 아이템 동시 처리 수 (virtual thread) */
        @DefaultValue("4") int concurrency) {
}
