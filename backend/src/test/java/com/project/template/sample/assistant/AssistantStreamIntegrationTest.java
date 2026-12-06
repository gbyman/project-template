package com.project.template.sample.assistant;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.http.HttpHeaders.AUTHORIZATION;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.asyncDispatch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.request;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.nio.charset.StandardCharsets;

import com.project.template.ApiIntegrationTestBase;
import com.project.template.user.User;
import com.project.template.user.UserRole;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

/**
 * [샘플] AI 어시스턴트 고유 동작 (프롬프트 검증, 가짜 생성기).
 * 스트림 공통 동작(헤더, 보안, traceId, 오류 이벤트, 연결 끊김)은 common/api/SseStreamIntegrationTest 에서 검증한다.
 */
class AssistantStreamIntegrationTest extends ApiIntegrationTestBase {

    private User user;

    @BeforeEach
    void setUp() {
        user = createUser(UserRole.USER);
    }

    private MockHttpServletRequestBuilder chat(String json) {
        return post("/api/assistant/chat")
                .header(AUTHORIZATION, bearer(user))
                .contentType(MediaType.APPLICATION_JSON)
                .accept(MediaType.TEXT_EVENT_STREAM, MediaType.APPLICATION_JSON)
                .content(json);
    }

    @Test
    void fakeGenerator_streamsDeltasThenDone() throws Exception {
        MvcResult started = mvc.perform(chat("{\"prompt\":\"안녕\"}")).andExpect(request().asyncStarted()).andReturn();
        MvcResult done = mvc.perform(asyncDispatch(started)).andExpect(status().isOk()).andReturn();

        String body = done.getResponse().getContentAsString(StandardCharsets.UTF_8);
        assertThat(body).contains("event:delta");
        assertThat(body.indexOf("event:done")).isGreaterThan(body.lastIndexOf("event:delta"));
    }

    @Test
    void blankPrompt_returns400ApiResponseWithoutStreaming() throws Exception {
        mvc.perform(chat("{\"prompt\":\"   \"}"))
                .andExpect(status().isBadRequest())
                .andExpect(request().asyncNotStarted())
                .andExpect(jsonPath("$.error.code").value("C001"))
                .andExpect(jsonPath("$.error.fieldErrors[0].field").value("prompt"));
    }

    @Test
    void tooLongPrompt_returns400ApiResponseWithoutStreaming() throws Exception {
        mvc.perform(chat("{\"prompt\":\"" + "a".repeat(4001) + "\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(request().asyncNotStarted())
                .andExpect(jsonPath("$.error.fieldErrors[0].field").value("prompt"));
    }
}
