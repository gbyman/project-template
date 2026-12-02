package com.fde.template.batch;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/** {@code app.batch.*} - 배치별 설정 (cron 은 환경변수로 고객사별 조정) */
@ConfigurationProperties("app.batch")
public record AppBatchProperties(NoticeArchive noticeArchive) {

    public record NoticeArchive(
            @DefaultValue("0 0 3 * * *") String cron,
            @DefaultValue("365") int retentionDays,
            @DefaultValue("100") int chunkSize,
            /* 청크 내 아이템 동시 처리 수 (virtual thread) */
            @DefaultValue("4") int concurrency) {
    }
}
