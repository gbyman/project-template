package com.project.template.sample.notice;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.ByteArrayOutputStream;
import java.time.LocalDate;

import com.project.template.IntegrationTestBase;
import com.project.template.batch.BatchJobRunner;
import com.project.template.common.api.PageQuery;
import com.project.template.sample.notice.domain.NoticeCategory;
import com.project.template.sample.notice.dto.NoticeDtos.NoticeCreateRequest;
import com.project.template.sample.notice.dto.NoticeDtos.NoticeSearchCondition;
import com.project.template.sample.notice.service.NoticeService;
import org.junit.jupiter.api.Test;
import org.springframework.batch.core.job.Job;
import org.springframework.batch.core.job.parameters.JobParametersBuilder;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.jdbc.core.JdbcTemplate;

class NoticeIntegrationTest extends IntegrationTestBase {

    @Autowired
    NoticeService noticeService;

    @Autowired
    BatchJobRunner batchJobRunner;

    @Autowired
    @Qualifier("noticeArchiveJob")
    Job noticeArchiveJob;

    @Autowired
    JdbcTemplate jdbcTemplate;

    private static final NoticeSearchCondition ALL = new NoticeSearchCondition(null, null, null, null);

    @Test
    void jpaInsert_isVisibleToMyBatis_inSameTransaction() {
        long before = noticeService.search(ALL, PageQuery.of(0, 1)).totalElements();

        long countInSameTx = noticeService.createAndCount(
                new NoticeCreateRequest("같은 트랜잭션", "본문", NoticeCategory.GENERAL, false));

        assertThat(countInSameTx).isEqualTo(before + 1);
    }

    @Test
    void searchWithDynamicConditionAndSafeSort() {
        noticeService.create(new NoticeCreateRequest("검색대상 키워드", "본문", NoticeCategory.EVENT, false));

        var page = noticeService.search(
                new NoticeSearchCondition("키워드", NoticeCategory.EVENT, null, null),
                new PageQuery(0, 10, "title; DROP TABLE notice", "ASC"));   // 허용되지 않은 정렬키 → 기본값

        assertThat(page.content()).isNotEmpty();
        assertThat(page.content()).allMatch(r -> r.category().equals("EVENT"));
    }

    @Test
    void periodSearch_isHalfOpen_fromInclusive_toExclusive() {
        jdbcTemplate.update("""
                INSERT INTO notice (title, content, category, pinned, created_at, created_by, updated_at, updated_by)
                VALUES ('period-in', 'x', 'GENERAL', false, '2001-03-01 00:00:00', 't', now(), 't'),
                       ('period-last', 'x', 'GENERAL', false, '2001-03-31 23:59:59', 't', now(), 't'),
                       ('period-out', 'x', 'GENERAL', false, '2001-04-01 00:00:00', 't', now(), 't')
                """);

        var page = noticeService.search(
                new NoticeSearchCondition("period-", null, LocalDate.of(2001, 3, 1), LocalDate.of(2001, 4, 1)),
                PageQuery.of(0, 10));

        assertThat(page.content()).extracting(r -> r.title()).containsExactlyInAnyOrder("period-in", "period-last");
    }

    @Test
    void excelExport_streamsXlsx() {
        noticeService.create(new NoticeCreateRequest("엑셀", "본문", NoticeCategory.SYSTEM, false));
        ByteArrayOutputStream out = new ByteArrayOutputStream();

        noticeService.exportExcel(ALL, out);

        // xlsx = zip → "PK" 시그니처
        assertThat(out.toByteArray()).startsWith((byte) 'P', (byte) 'K');
    }

    @Test
    void archiveBatch_archivesOldUnpinnedNotices() {
        jdbcTemplate.update("""
                INSERT INTO notice (title, content, category, pinned, created_at, created_by, updated_at, updated_by)
                VALUES ('old', 'old', 'GENERAL', false, now() - interval '400 days', 't', now(), 't'),
                       ('old-pinned', 'old', 'GENERAL', true, now() - interval '400 days', 't', now(), 't')
                """);

        var result = batchJobRunner.run(noticeArchiveJob,
                new JobParametersBuilder().addLong("retentionDays", 365L));

        assertThat(result.status()).isEqualTo("COMPLETED");
        assertThat(jdbcTemplate.queryForObject(
                "SELECT archived FROM notice WHERE title = 'old'", Boolean.class)).isTrue();
        assertThat(jdbcTemplate.queryForObject(
                "SELECT archived FROM notice WHERE title = 'old-pinned'", Boolean.class)).isFalse();
    }
}
