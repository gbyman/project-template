package com.project.template.sample.notice;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.stream.IntStream;

import com.project.template.IntegrationTestBase;
import com.project.template.batch.BatchJobRunner;
import com.project.template.common.api.PageQuery;
import com.project.template.common.exception.BusinessException;
import com.project.template.common.util.ParallelUtils;
import com.project.template.sample.notice.domain.NoticeCategory;
import com.project.template.sample.notice.domain.NoticeErrorCode;
import com.project.template.sample.notice.dto.NoticeDtos.NoticeCreateRequest;
import com.project.template.sample.notice.dto.NoticeDtos.NoticeSearchCondition;
import com.project.template.sample.notice.service.NoticeService;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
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
    void excelExport_streamsXlsx() throws Exception {
        noticeService.create(new NoticeCreateRequest("엑셀", "본문", NoticeCategory.SYSTEM, false));
        ByteArrayOutputStream out = new ByteArrayOutputStream();

        noticeService.exportExcel(ALL, out);

        try (XSSFWorkbook wb = new XSSFWorkbook(new ByteArrayInputStream(out.toByteArray()))) {
            var sheet = wb.getSheetAt(0);
            List<String> headers = new ArrayList<>();
            sheet.getRow(0).forEach(c -> headers.add(c.getStringCellValue()));
            assertThat(headers).contains("번호", "분류", "제목");
            assertThat(sheet.getLastRowNum()).isGreaterThanOrEqualTo(1);
            List<String> titles = new ArrayList<>();
            for (int r = 1; r <= sheet.getLastRowNum(); r++) {
                titles.add(sheet.getRow(r).getCell(headers.indexOf("제목")).getStringCellValue());
            }
            assertThat(titles).contains("엑셀");
        }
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

    @Test
    void viewingAMissingNoticeIsNotFound() {
        assertThatThrownBy(() -> noticeService.getAndIncreaseView(Long.MAX_VALUE))
                .isInstanceOfSatisfying(BusinessException.class,
                        e -> assertThat(e.getErrorCode()).isEqualTo(NoticeErrorCode.NOTICE_NOT_FOUND));
    }

    @Test
    void viewingKeepsTheLastEditor_andConcurrentViewsAreAllCounted() {
        Long id = jdbcTemplate.queryForObject("""
                INSERT INTO notice (title, content, category, pinned, created_at, created_by, updated_at, updated_by)
                VALUES ('view-count', 'x', 'GENERAL', false, '2001-01-01 00:00:00', 'author', '2001-01-01 00:00:00', 'author')
                RETURNING id
                """, Long.class);

        ParallelUtils.runConcurrently(IntStream.range(0, 10).boxed().toList(), i -> noticeService.getAndIncreaseView(id), 10);

        Map<String, Object> row = jdbcTemplate.queryForMap(
                "SELECT view_count, updated_by, updated_at FROM notice WHERE id = ?", id);
        assertThat(((Number) row.get("view_count")).longValue()).isEqualTo(10);
        assertThat(row.get("updated_by")).isEqualTo("author");   // 조회는 수정이 아니다
        assertThat(row.get("updated_at").toString()).startsWith("2001-01-01");
    }

    @Test
    void keywordSearchTreatsPercentAndUnderscoreLiterally() {
        String tag = "lk" + java.util.UUID.randomUUID().toString().substring(0, 8);
        noticeService.create(new NoticeCreateRequest(tag + " 50%", "본문", NoticeCategory.GENERAL, false));
        noticeService.create(new NoticeCreateRequest(tag + " 500", "본문", NoticeCategory.GENERAL, false));
        noticeService.create(new NoticeCreateRequest(tag + " a_b", "본문", NoticeCategory.GENERAL, false));
        noticeService.create(new NoticeCreateRequest(tag + " axb", "본문", NoticeCategory.GENERAL, false));

        assertThat(titles(tag + " 50%")).containsExactly(tag + " 50%");
        assertThat(titles(tag + " a_b")).containsExactly(tag + " a_b");
    }

    private java.util.List<String> titles(String keyword) {
        return noticeService.search(new NoticeSearchCondition(keyword, null, null, null), PageQuery.of(0, 50))
                .content().stream().map(r -> r.title()).toList();
    }
}
