package com.project.template.common.exception;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.http.HttpHeaders.AUTHORIZATION;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.project.template.ApiIntegrationTestBase;
import com.project.template.user.User;
import com.project.template.user.UserRole;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.http.MediaType;

/** 잘못된 요청 본문·바인딩 실패 입력값(개인정보·비밀번호일 수 있음)은 응답·로그에 남기지 않는다 */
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
