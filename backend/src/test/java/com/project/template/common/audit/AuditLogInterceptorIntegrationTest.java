package com.project.template.common.audit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.http.HttpHeaders.AUTHORIZATION;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.asyncDispatch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.request;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.net.URI;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.stream.IntStream;

import com.project.template.ApiIntegrationTestBase;
import com.project.template.support.AuditRows;
import com.project.template.support.TestAuditController;
import com.project.template.user.User;
import com.project.template.user.UserRole;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;

/** @AuditLog 인터셉터 - 결과·행위자·대상·IP·traceId·사유 기록 */
class AuditLogInterceptorIntegrationTest extends ApiIntegrationTestBase {

    @Autowired
    JdbcTemplate jdbc;

    private User user;

    @BeforeEach
    void setUp() {
        user = createUser(UserRole.USER);
    }

    private Map<String, Object> latest(String action) {
        Map<String, Object> row = AuditRows.latest(jdbc, action, user.getLoginId());
        assertThat(row).as("audit row %s", action).isNotNull();
        return row;
    }

    @Test
    void successRecordsActorTargetIpTrace() throws Exception {
        String traceId = mvc.perform(post("/api/test/audit/items/42").header(AUTHORIZATION, bearer(user)))
                .andExpect(status().isOk())
                .andReturn().getResponse().getHeader("X-Trace-Id");

        Map<String, Object> row = latest("TEST_ACTION");
        assertThat(row).containsEntry("actor_role", "USER")
                .containsEntry("target_type", "ITEM").containsEntry("target_ids", "42")
                .containsEntry("result", "SUCCESS").containsEntry("client_ip", "127.0.0.1")
                .containsEntry("trace_id", traceId);
        assertThat(((Number) row.get("actor_id")).longValue()).isEqualTo(user.getId());
        assertThat(row.get("error_code")).isNull();
        assertThat(traceId).isNotBlank();
    }

    @Test
    void businessFailureRecordsErrorCode() throws Exception {
        mvc.perform(post("/api/test/audit/conflict").header(AUTHORIZATION, bearer(user)))
                .andExpect(status().isConflict());
        assertThat(latest("TEST_CONFLICT")).containsEntry("result", "FAILURE").containsEntry("error_code", "C409");
    }

    @Test
    void missingReasonRejectedBeforeHandler() throws Exception {
        int handled = TestAuditController.DOWNLOAD_HANDLED.get();
        mvc.perform(get("/api/test/audit/download").header(AUTHORIZATION, bearer(user)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error.code").value("C001"))
                .andExpect(jsonPath("$.error.fieldErrors[0].field").value("reason"))
                .andExpect(jsonPath("$.error.fieldErrors[0].reason").value("개인정보 다운로드 사유를 입력하세요."));

        assertThat(TestAuditController.DOWNLOAD_HANDLED.get()).isEqualTo(handled);
        Map<String, Object> row = latest("TEST_DOWNLOAD");
        assertThat(row).containsEntry("result", "FAILURE").containsEntry("error_code", "C001");
        assertThat(row.get("reason")).isNull();
    }

    @Test
    void reasonIsDecodedAndStored() throws Exception {
        mvc.perform(get("/api/test/audit/download").header(AUTHORIZATION, bearer(user))
                        .header(AccessReason.HEADER, URLEncoder.encode("월간 점검 대응", StandardCharsets.UTF_8).replace("+", "%20")))
                .andExpect(status().isOk());
        Map<String, Object> row = latest("TEST_DOWNLOAD");
        assertThat(row).containsEntry("reason", "월간 점검 대응").containsEntry("target_count", 3)
                .containsEntry("target_type", "USER").containsEntry("result", "SUCCESS");
    }

    @Test
    void personalDataInReasonIsMasked() throws Exception {
        mvc.perform(get("/api/test/audit/download").header(AUTHORIZATION, bearer(user))
                        .header(AccessReason.HEADER, URLEncoder.encode("문의 010-1234-5678 확인", StandardCharsets.UTF_8).replace("+", "%20")))
                .andExpect(status().isOk());
        assertThat((String) latest("TEST_DOWNLOAD").get("reason")).contains("010-****-5678").doesNotContain("1234-5678");
    }

    @Test
    void contextTargetsAndCount() throws Exception {
        mvc.perform(get("/api/test/audit/list").header(AUTHORIZATION, bearer(user))).andExpect(status().isOk());
        assertThat(latest("TEST_LIST")).containsEntry("target_ids", "a,b").containsEntry("target_count", 2);
    }

    @Test
    void queryStringBecomesMaskedDetail() throws Exception {
        mvc.perform(get("/api/test/audit/list?keyword=010-1234-5678&page=0").header(AUTHORIZATION, bearer(user)))
                .andExpect(status().isOk());
        assertThat((String) latest("TEST_LIST").get("detail"))
                .contains("keyword=").contains("010-****-5678").doesNotContain("1234-5678");
    }

    @Test
    void asyncHandlerKeepsContextAndRecordsOnce() throws Exception {
        var started = mvc.perform(get("/api/test/audit/async").header(AUTHORIZATION, bearer(user)))
                .andExpect(request().asyncStarted())
                .andReturn();
        mvc.perform(asyncDispatch(started)).andExpect(status().isOk());

        assertThat(latest("TEST_ASYNC")).containsEntry("target_ids", "x,y").containsEntry("target_count", 2)
                .containsEntry("result", "SUCCESS");
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM audit_log WHERE action = 'TEST_ASYNC' AND actor_login_id = ?",
                Long.class, user.getLoginId())).isEqualTo(1);
    }

    @Test
    void encodedSecretsInQueryAreFullyMasked() throws Exception {
        // URI 로 넘겨야 MockMvc 가 % 를 다시 인코딩하지 않는다 (실제 브라우저 요청과 같은 쿼리 문자열)
        mvc.perform(get(URI.create("/api/test/audit/list?keyword=kim&password=Sec%26LEAKA%20LEAKB&accessToken=abc%2BLEAKC%2Fd%3D"))
                        .header(AUTHORIZATION, bearer(user)))
                .andExpect(status().isOk());
        assertThat((String) latest("TEST_LIST").get("detail"))
                .contains("keyword=kim").contains("password=****")
                .doesNotContain("LEAKA").doesNotContain("LEAKB").doesNotContain("LEAKC");
    }

    @Test
    void unannotatedIsNotRecorded() throws Exception {
        long before = AuditRows.count(jdbc);
        mvc.perform(get("/api/test/audit/plain").header(AUTHORIZATION, bearer(user))).andExpect(status().isOk());
        assertThat(AuditRows.count(jdbc)).isEqualTo(before);
    }

    @Test
    void fullMaxSizePageOfTargetsIsKept() {
        // 목록 API 는 한 페이지 최대 1000건 - 그 전부가 접속기록 대상으로 남아야 한다
        List<Integer> ids = IntStream.range(0, 1000).boxed().toList();
        String joined = AuditLogInterceptor.joinTargets(ids);
        assertThat(joined).startsWith("0,1,2").endsWith(",998,999");
        assertThat(joined.split(",")).hasSize(1000);
        assertThat(AuditLogInterceptor.joinTargets(List.of(1, 2))).isEqualTo("1,2");
    }

    @Test
    void targetsBeyondTheMaxPageSizeAreCapped() {
        String joined = AuditLogInterceptor.joinTargets(IntStream.range(0, 1001).boxed().toList());
        assertThat(joined).endsWith(",999,...");
        assertThat(joined.split(",")).hasSize(1001);   // 1000개 + "..."
    }

    @Test
    void adminUserSearchOfMaxPageRecordsEveryUser() throws Exception {
        User admin = createUser(UserRole.ADMIN);
        String keyword = uniqueId("pg");
        List<String> loginIds = IntStream.range(0, 120).mapToObj(i -> keyword + "-" + i).toList();
        loginIds.forEach(id -> createUser(id, UserRole.USER, DEFAULT_PASSWORD));

        mvc.perform(get("/api/admin/users?keyword=" + keyword + "&size=1000").header(AUTHORIZATION, bearer(admin)))
                .andExpect(status().isOk());

        Map<String, Object> row = AuditRows.latest(jdbc, AuditActions.PERSONAL_DATA_VIEW, admin.getLoginId());
        assertThat(((String) row.get("target_ids")).split(",")).containsExactlyInAnyOrderElementsOf(loginIds);
    }

    @Test
    void failureAfterTheResponseWasCommittedIsRecordedAsFailure() {
        try {
            mvc.perform(get("/api/test/audit/committed-then-fail").header(AUTHORIZATION, bearer(user)));
        } catch (Exception ignored) {
            // 커밋된 응답에 오류 바디를 못 쓰면 MockMvc 가 예외를 올릴 수 있다 - 기록만 확인한다
        }
        assertThat(latest("TEST_COMMITTED_FAIL")).containsEntry("result", "FAILURE").containsEntry("error_code", "F500");
    }
}
