package com.fde.template.common.api;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.http.HttpHeaders.AUTHORIZATION;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;

import java.util.Map;

import com.fde.template.ApiIntegrationTestBase;
import com.fde.template.user.User;
import com.fde.template.user.UserRole;
import com.jayway.jsonpath.JsonPath;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

/**
 * 응답 JSON 계약 - 프론트(shared/api/types.ts 의 ApiResponse, client.ts)가 기대하는 형태를 고정한다.
 * 필드명/생략 규칙을 바꾸면 프론트도 함께 바꿔야 하므로 여기서 먼저 실패하게 한다.
 */
class ApiResponseContractIntegrationTest extends ApiIntegrationTestBase {

    private static final String NOTICE = "{\"title\":\"%s\",\"content\":\"내용\",\"category\":\"GENERAL\",\"pinned\":false}";

    private User user;

    @BeforeEach
    void setUp() {
        user = createUser(UserRole.USER);
    }

    private Map<String, Object> call(MockHttpServletRequestBuilder request, int expectedStatus) throws Exception {
        MvcResult result = mvc.perform(request.header(AUTHORIZATION, bearer(user))).andReturn();
        assertThat(result.getResponse().getStatus()).isEqualTo(expectedStatus);
        return JsonPath.read(result.getResponse().getContentAsString(), "$");
    }

    private Long createNotice() throws Exception {
        Map<String, Object> body = call(post("/api/notices").contentType(MediaType.APPLICATION_JSON)
                .content(NOTICE.formatted("계약 테스트")), 201);
        return ((Number) body.get("data")).longValue();
    }

    @Test
    void successWithData() throws Exception {
        Map<String, Object> body = call(get("/api/notices/{id}", createNotice()), 200);

        assertThat(body).containsOnlyKeys("success", "data", "traceId", "timestamp");
        assertThat(body.get("success")).isEqualTo(true);
        assertThat(body.get("data")).isInstanceOf(Map.class);
        assertThat((String) body.get("traceId")).matches("[a-zA-Z0-9]{8,64}");
        assertThat((String) body.get("timestamp")).matches("\\d{4}-\\d{2}-\\d{2}T\\d{2}:\\d{2}:\\d{2}.*"); // ISO-8601 문자열
    }

    @Test
    void successWithoutData_omitsDataField() throws Exception {
        Map<String, Object> body = call(put("/api/notices/{id}", createNotice()).contentType(MediaType.APPLICATION_JSON)
                .content(NOTICE.formatted("수정")), 200);

        assertThat(body).containsOnlyKeys("success", "traceId", "timestamp");
        assertThat(body.get("success")).isEqualTo(true);
    }

    @Test
    void pageResponseShape() throws Exception {
        Map<String, Object> body = call(get("/api/notices").param("page", "0").param("size", "5"), 200);

        assertThat((Map<String, Object>) body.get("data"))
                .containsOnlyKeys("content", "page", "size", "totalElements", "totalPages");
    }

    @Test
    void businessError_hasErrorWithoutData() throws Exception {
        Map<String, Object> body = call(get("/api/notices/{id}", Long.MAX_VALUE), 404);

        assertThat(body).containsOnlyKeys("success", "error", "traceId", "timestamp");
        assertThat(body.get("success")).isEqualTo(false);
        // fieldErrors 는 비어 있으면 생략 (프론트는 없으면 [] 로 처리)
        assertThat((Map<String, Object>) body.get("error")).containsOnlyKeys("code", "message");
    }

    @Test
    void validationError_hasFieldErrors() throws Exception {
        Map<String, Object> body = call(post("/api/notices").contentType(MediaType.APPLICATION_JSON)
                .content(NOTICE.formatted("")), 400);

        Map<String, Object> error = (Map<String, Object>) body.get("error");
        assertThat(error).containsOnlyKeys("code", "message", "fieldErrors");
        assertThat(JsonPath.<String>read(error, "$.fieldErrors[0].field")).isEqualTo("title");
        assertThat(JsonPath.<String>read(error, "$.fieldErrors[0].reason")).isNotBlank();
    }
}
