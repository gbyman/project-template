package com.project.template.common.exception;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.http.HttpHeaders.AUTHORIZATION;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.project.template.ApiIntegrationTestBase;
import com.project.template.user.UserRole;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.http.MediaType;

/** 잘못된 요청 본문의 값(개인정보·비밀번호일 수 있음)은 로그에 남기지 않는다 */
@ExtendWith(OutputCaptureExtension.class)
class RequestInputLoggingIntegrationTest extends ApiIntegrationTestBase {

    @Test
    void unreadableBodyValueIsNotLogged(CapturedOutput output) throws Exception {
        String typed = "Pw!" + uniqueId("secret");
        mvc.perform(post("/api/admin/users").header(AUTHORIZATION, bearer(createUser(UserRole.ADMIN)))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"loginId\":\"abc123\",\"name\":\"n\",\"role\":\"%s\",\"password\":\"x\"}".formatted(typed)))
                .andExpect(status().isBadRequest());

        assertThat(output.getAll()).doesNotContain(typed);
    }

    /** bcrypt 는 72바이트까지만 비교한다 - 더 긴 로그인 비밀번호도 500 이 아니라 일반 실패 */
    @Test
    void overlongLoginPasswordIsAnOrdinaryFailure() throws Exception {
        login(createUser(UserRole.USER), "가".repeat(100))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.error.code").value("A003"));
    }
}
