package com.project.template.sample.notice;

import static org.springframework.http.HttpHeaders.AUTHORIZATION;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.project.template.ApiIntegrationTestBase;
import com.project.template.user.User;
import com.project.template.user.UserRole;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/** [샘플] 공지 보관 배치 수동 실행 (POST /api/admin/batch/notice-archive?retentionDays=1~3650, 기본 365) */
class NoticeArchiveBatchIntegrationTest extends ApiIntegrationTestBase {

    private User admin;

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
