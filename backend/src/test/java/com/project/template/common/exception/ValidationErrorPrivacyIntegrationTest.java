package com.project.template.common.exception;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.http.HttpHeaders.AUTHORIZATION;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.project.template.ApiIntegrationTestBase;
import com.project.template.user.User;
import com.project.template.user.UserRole;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;

/** 바인딩 실패(타입 불일치)의 기본 메시지에는 입력값이 들어 있다 - 응답·로그에 남기지 않는다 */
@ExtendWith(OutputCaptureExtension.class)
class ValidationErrorPrivacyIntegrationTest extends ApiIntegrationTestBase {

    @Test
    void typeMismatchOnAModelAttributeDoesNotEchoTheValue(CapturedOutput output) throws Exception {
        User admin = createUser(UserRole.ADMIN);
        String typed = "Secret" + uniqueId("");
        String body = mvc.perform(get("/api/admin/users").param("enabled", typed).header(AUTHORIZATION, bearer(admin)))
                .andExpect(status().isBadRequest())
                .andReturn().getResponse().getContentAsString();

        assertThat(body).doesNotContain(typed);
        assertThat(output.getAll()).doesNotContain(typed);
    }
}
