package com.project.template.auth;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.project.template.ApiIntegrationTestBase;
import com.project.template.user.User;
import com.project.template.user.UserRole;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.ResultActions;

/** 로그인 무차별 대입 방지: 연속 실패 시 계정 일시 잠금 (기본 5회 / 15분, app.login.*) */
class LoginLockIntegrationTest extends ApiIntegrationTestBase {

    private static final int MAX_FAILURES = 5;

    @Autowired
    JdbcTemplate jdbcTemplate;

    private void failTimes(User user, int times) throws Exception {
        for (int i = 0; i < times; i++) {
            login(user, "wrong-password").andExpect(jsonPath("$.error.code").value("A003"));
        }
    }

    @Test
    void accountIsLockedAfterConsecutiveFailures_evenForCorrectPassword() throws Exception {
        User user = createUser(UserRole.USER);
        failTimes(user, MAX_FAILURES);

        // 잠긴 계정도 없는 아이디·틀린 비밀번호와 같은 응답 - 다르면 잠김(A102)으로 계정 존재 여부가 드러난다
        login(user, DEFAULT_PASSWORD)
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.error.code").value("A003"))
                .andExpect(header().doesNotExist(HttpHeaders.SET_COOKIE));
    }

    @Test
    void lockedAccountAnswersExactlyLikeAnUnknownId() throws Exception {
        User user = createUser(UserRole.USER);
        failTimes(user, MAX_FAILURES);

        String locked = login(user, DEFAULT_PASSWORD)
                .andExpect(status().isUnauthorized())
                .andReturn().getResponse().getContentAsString();
        String unknown = login(uniqueId("nobody-"), "wrong-password")
                .andExpect(status().isUnauthorized())
                .andReturn().getResponse().getContentAsString();
        assertThat(errorOf(locked)).isNotBlank().isEqualTo(errorOf(unknown));
    }

    private static String errorOf(String body) {
        return body.replaceAll("\"traceId\":\"[^\"]*\"", "").replaceAll("\"timestamp\":\"[^\"]*\"", "");
    }

    @Test
    void failuresBelowThresholdDoNotLock() throws Exception {
        User user = createUser(UserRole.USER);
        failTimes(user, MAX_FAILURES - 1);

        login(user, DEFAULT_PASSWORD).andExpect(status().isOk());
    }

    @Test
    void successfulLoginResetsFailureCount() throws Exception {
        User user = createUser(UserRole.USER);
        failTimes(user, MAX_FAILURES - 1);
        login(user, DEFAULT_PASSWORD).andExpect(status().isOk());

        failTimes(user, MAX_FAILURES - 1);
        login(user, DEFAULT_PASSWORD).andExpect(status().isOk());
    }

    @Test
    void lockExpiresAfterLockDuration() throws Exception {
        User user = createUser(UserRole.USER);
        failTimes(user, MAX_FAILURES);

        // 잠금 시간이 지난 것으로 만든다
        jdbcTemplate.update("UPDATE users SET locked_until = now() - interval '1 second' WHERE id = ?", user.getId());

        login(user, DEFAULT_PASSWORD).andExpect(status().isOk());
    }

    @Test
    void lockIsPerAccount() throws Exception {
        User attacked = createUser(UserRole.USER);
        User bystander = createUser(UserRole.USER);
        failTimes(attacked, MAX_FAILURES);

        login(bystander, DEFAULT_PASSWORD).andExpect(status().isOk());
    }
}
