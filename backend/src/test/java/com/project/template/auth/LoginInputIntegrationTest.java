package com.project.template.auth;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.project.template.ApiIntegrationTestBase;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;

/** 로그인 아이디는 계정 아이디 형식(User.LOGIN_ID_REGEX)만 받는다 - 로그·감사 기록에 입력값이 그대로 남기 때문 */
class LoginInputIntegrationTest extends ApiIntegrationTestBase {

    @Autowired
    JdbcTemplate jdbc;

    @Test
    void loginIdWithALineBreakIsRejected() throws Exception {
        // 텍스트 로그에 가짜 줄을 끼워 넣는 시도
        login("x\\n2026-01-01 INFO [Login] success loginId=admin", "whatever")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error.fieldErrors[0].field").value("loginId"));
    }

    @Test
    void passwordTypedIntoTheIdBoxIsNotWrittenToTheAuditLog() throws Exception {
        String typed = "Pw!" + uniqueId("");   // 아이디 칸에 잘못 친 비밀번호
        login(typed, "whatever").andExpect(status().isBadRequest());

        Long rows = jdbc.queryForObject("SELECT COUNT(*) FROM audit_log WHERE actor_login_id = ?", Long.class, typed);
        assertThat(rows).isZero();
    }
}
