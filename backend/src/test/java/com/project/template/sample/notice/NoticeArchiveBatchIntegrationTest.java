package com.project.template.sample.notice;

import static org.springframework.http.HttpHeaders.AUTHORIZATION;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import static org.assertj.core.api.Assertions.assertThat;

import com.project.template.ApiIntegrationTestBase;
import com.project.template.common.util.DateTimeUtils;
import java.time.Duration;
import java.time.LocalDateTime;
import com.project.template.user.User;
import com.project.template.user.UserRole;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;

/** [샘플] 공지 보관 배치 수동 실행 (POST /api/admin/batch/notice-archive?retentionDays=1~3650, 기본 365) */
class NoticeArchiveBatchIntegrationTest extends ApiIntegrationTestBase {

    private User admin;

    @Autowired
    JdbcTemplate jdbcTemplate;

    @BeforeEach
    void setUp() {
        admin = createUser(UserRole.ADMIN);
    }

    @Test
    void defaultRetention_completes() throws Exception {
        mvc.perform(post("/api/admin/batch/notice-archive").header(AUTHORIZATION, bearer(admin)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.jobName").value("noticeArchiveJob"))
                .andExpect(jsonPath("$.data.status").value("COMPLETED"));
    }

    /** 보관 시각은 DB 서버 시계(시간대가 다를 수 있음)가 아니라 앱 시계(KST)로 남긴다 */
    @Test
    void archivedAtUsesApplicationClock() throws Exception {
        LocalDateTime old = DateTimeUtils.now().minusYears(2);
        String title = uniqueId("archive-clock-");   // DB 를 공유하는 다른 테스트의 제목과 겹치지 않게
        jdbcTemplate.update("""
                INSERT INTO notice (title, content, category, pinned, view_count, archived, created_at, created_by, updated_at, updated_by)
                VALUES (?, 'c', 'GENERAL', false, 0, false, ?, 'test', ?, 'test')""", title, old, old);
        Long id = jdbcTemplate.queryForObject("SELECT id FROM notice WHERE title = ?", Long.class, title);

        mvc.perform(post("/api/admin/batch/notice-archive").param("retentionDays", "1").header(AUTHORIZATION, bearer(admin)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("COMPLETED"));

        LocalDateTime archivedAt = jdbcTemplate.queryForObject("SELECT archived_at FROM notice WHERE id = ?", LocalDateTime.class, id);
        assertThat(Duration.between(archivedAt, DateTimeUtils.now()).abs()).isLessThan(Duration.ofMinutes(5));
    }

    @ParameterizedTest
    @ValueSource(strings = {"0", "3651"})
    void retentionOutOfRange_is400(String days) throws Exception {
        mvc.perform(post("/api/admin/batch/notice-archive").param("retentionDays", days).header(AUTHORIZATION, bearer(admin)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error.code").value("C001"));
    }

    @Test
    void retentionNotNumber_is400() throws Exception {
        mvc.perform(post("/api/admin/batch/notice-archive").param("retentionDays", "abc").header(AUTHORIZATION, bearer(admin)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error.code").value("C001"));
    }
}
