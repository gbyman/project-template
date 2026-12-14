package com.project.template.common.audit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.http.HttpHeaders.AUTHORIZATION;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.UUID;

import com.jayway.jsonpath.JsonPath;
import com.project.template.ApiIntegrationTestBase;
import com.project.template.support.AuditRows;
import com.project.template.user.User;
import com.project.template.user.UserRole;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.web.servlet.ResultActions;

/** 템플릿 핵심 행위의 감사 기록 - 인증 · 관리자 사용자 관리 · 개인정보 조회 · 접근 거부 · 첨부 다운로드 · 배치 */
class AuditTrailIntegrationTest extends ApiIntegrationTestBase {

    private static final String NEW_PASSWORD = "Chg-9876!x";

    @Autowired
    JdbcTemplate jdbc;

    private Map<String, Object> latest(String action, String actor) {
        Map<String, Object> row = AuditRows.latest(jdbc, action, actor);
        assertThat(row).as("audit row %s by %s", action, actor).isNotNull();
        return row;
    }

    private ResultActions adminPost(User admin, String path, String body) throws Exception {
        return mvc.perform(post("/api/admin/users" + path).header(AUTHORIZATION, bearer(admin))
                .contentType(MediaType.APPLICATION_JSON).content(body));
    }

    private ResultActions changeRole(String bearer, String loginId, UserRole role) throws Exception {
        return mvc.perform(patch("/api/admin/users/{loginId}/role", loginId).header(AUTHORIZATION, bearer)
                .contentType(MediaType.APPLICATION_JSON).content("{\"role\":\"" + role + "\"}"));
    }

    // ---------------- 인증 ----------------

    @Test
    void loginSuccessRecordsUser() throws Exception {
        User user = createUser(UserRole.USER);
        login(user.getLoginId(), DEFAULT_PASSWORD).andExpect(status().isOk());
        Map<String, Object> row = latest(AuditActions.LOGIN, user.getLoginId());
        assertThat(row).containsEntry("actor_role", "USER").containsEntry("result", "SUCCESS");
        assertThat(((Number) row.get("actor_id")).longValue()).isEqualTo(user.getId());
    }

    /** 프록시(nginx)가 덮어쓴 X-Forwarded-For 가 접속 IP 로 남는다 - forwarded 헤더 전략 설정이 빠지면 프록시 IP 가 남는다 */
    @Test
    void loginRecordsForwardedClientIp() throws Exception {
        User user = createUser(UserRole.USER);
        mvc.perform(post("/api/auth/login").header("X-Forwarded-For", "203.0.113.77")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"loginId\":\"%s\",\"password\":\"%s\"}".formatted(user.getLoginId(), DEFAULT_PASSWORD)))
                .andExpect(status().isOk());
        assertThat(latest(AuditActions.LOGIN, user.getLoginId())).containsEntry("client_ip", "203.0.113.77");
    }

    @Test
    void loginFailureRecordsInputId() throws Exception {
        User user = createUser(UserRole.USER);
        login(user.getLoginId(), "Wrong-1234!").andExpect(status().isUnauthorized());
        Map<String, Object> row = latest(AuditActions.LOGIN, user.getLoginId());
        assertThat(row).containsEntry("result", "FAILURE").containsEntry("error_code", "A003");
        assertThat(row.get("actor_id")).isNull();
    }

    @Test
    void unknownIdLoginRecorded() throws Exception {
        String loginId = "nobody-" + UUID.randomUUID().toString().substring(0, 8);
        login(loginId, "Wrong-1234!").andExpect(status().isUnauthorized());
        assertThat(latest(AuditActions.LOGIN, loginId)).containsEntry("result", "FAILURE").containsEntry("error_code", "A003");
    }

    @Test
    void logoutRecordsTokenOwner() throws Exception {
        User user = createUser(UserRole.USER);
        var result = login(user.getLoginId(), DEFAULT_PASSWORD).andExpect(status().isOk()).andReturn();
        Cookie cookie = refreshCookie(result);

        mvc.perform(post("/api/auth/logout").cookie(cookie)).andExpect(status().isOk());
        assertThat(latest(AuditActions.LOGOUT, user.getLoginId())).containsEntry("result", "SUCCESS");
    }

    @Test
    void passwordChangeRecorded() throws Exception {
        User user = createUser(UserRole.USER);
        mvc.perform(post("/api/auth/password").header(AUTHORIZATION, bearer(user)).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"currentPassword\":\"%s\",\"newPassword\":\"%s\"}".formatted(DEFAULT_PASSWORD, NEW_PASSWORD)))
                .andExpect(status().isOk());
        assertThat(latest(AuditActions.PASSWORD_CHANGE, user.getLoginId()))
                .containsEntry("target_type", "USER").containsEntry("target_ids", user.getLoginId())
                .containsEntry("result", "SUCCESS");
    }

    @Test
    void refreshAndMeAreNotRecorded() throws Exception {
        User user = createUser(UserRole.USER);
        var result = login(user.getLoginId(), DEFAULT_PASSWORD).andExpect(status().isOk()).andReturn();
        Cookie cookie = refreshCookie(result);
        long before = AuditRows.count(jdbc);

        mvc.perform(get("/api/auth/me").header(AUTHORIZATION, bearer(user))).andExpect(status().isOk());
        mvc.perform(post("/api/auth/refresh").cookie(cookie)).andExpect(status().isOk());

        assertThat(AuditRows.count(jdbc)).isEqualTo(before);
    }

    // ---------------- 관리자 사용자 관리 ----------------

    @Test
    void adminUserActionsRecorded() throws Exception {
        User admin = createUser(UserRole.ADMIN);
        String loginId = "aud-" + UUID.randomUUID().toString().substring(0, 8);

        adminPost(admin, "", "{\"loginId\":\"%s\",\"name\":\"신규\",\"role\":\"USER\",\"password\":\"%s\"}"
                .formatted(loginId, "Create-1234!")).andExpect(status().isCreated());
        adminPost(admin, "/" + loginId + "/reset-password", "{\"password\":\"%s\"}".formatted(NEW_PASSWORD))
                .andExpect(status().isOk());
        adminPost(admin, "/" + loginId + "/disable", "").andExpect(status().isOk());
        adminPost(admin, "/" + loginId + "/enable", "").andExpect(status().isOk());
        adminPost(admin, "/" + loginId + "/unlock", "").andExpect(status().isOk());

        for (String action : new String[] {AuditActions.USER_CREATE, AuditActions.USER_PASSWORD_RESET,
                AuditActions.USER_DISABLE, AuditActions.USER_ENABLE, AuditActions.USER_UNLOCK}) {
            assertThat(latest(action, admin.getLoginId())).as(action)
                    .containsEntry("target_type", "USER").containsEntry("target_ids", loginId)
                    .containsEntry("actor_role", "ADMIN").containsEntry("result", "SUCCESS");
        }
        // 비밀번호 값은 어디에도 남지 않는다
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM audit_log WHERE detail LIKE ? OR target_ids LIKE ?",
                Long.class, "%" + NEW_PASSWORD + "%", "%" + NEW_PASSWORD + "%")).isZero();
    }

    @Test
    void roleChangeRecordsDetail() throws Exception {
        User admin = createUser(UserRole.ADMIN);
        User target = createUser(UserRole.USER);
        changeRole(bearer(admin), target.getLoginId(), UserRole.ADMIN).andExpect(status().isOk());
        assertThat(latest(AuditActions.USER_ROLE_CHANGE, admin.getLoginId()))
                .containsEntry("target_ids", target.getLoginId()).containsEntry("detail", "role=ADMIN")
                .containsEntry("result", "SUCCESS");
    }

    @Test
    void selfDemotionFailureRecorded() throws Exception {
        User admin = createUser(UserRole.ADMIN);
        changeRole(bearer(admin), admin.getLoginId(), UserRole.USER).andExpect(status().isConflict());
        assertThat(latest(AuditActions.USER_ROLE_CHANGE, admin.getLoginId()))
                .containsEntry("result", "FAILURE").containsEntry("error_code", "U003");
    }

    @Test
    void demotedAdminForbiddenRecorded() throws Exception {
        User a = createUser(UserRole.ADMIN);
        User b = createUser(UserRole.ADMIN);
        String bToken = bearer(b);
        // API 로 강등하면 세션 버전이 올라 예전 토큰은 인증에서 401 (SecurityIntegrationTest.SessionInvalidation).
        // 여기서는 DB 만 바뀐 경우의 2차 방어(ActiveAdminGuard)가 실패를 기록하는지 본다
        jdbc.update("UPDATE users SET role = 'USER' WHERE id = ?", b.getId());

        changeRole(bToken, a.getLoginId(), UserRole.USER).andExpect(status().isForbidden());
        assertThat(latest(AuditActions.USER_ROLE_CHANGE, b.getLoginId()))
                .containsEntry("target_ids", a.getLoginId())
                .containsEntry("result", "FAILURE").containsEntry("error_code", "A100");
    }

    @Test
    void userListRecordsSubjects() throws Exception {
        User admin = createUser(UserRole.ADMIN);
        String keyword = "pv-" + UUID.randomUUID().toString().substring(0, 8);
        User first = userRepository.save(new User(keyword + "-1", passwordEncoder.encode(DEFAULT_PASSWORD), "조회대상",
                null, UserRole.USER));
        User second = userRepository.save(new User(keyword + "-2", passwordEncoder.encode(DEFAULT_PASSWORD), "조회대상",
                null, UserRole.USER));

        // 실제 요청처럼 쿼리 문자열로 보낸다 (MockMvc .param() 은 getQueryString() 을 채우지 않는다)
        mvc.perform(get("/api/admin/users?keyword=" + keyword + "&size=100")
                .header(AUTHORIZATION, bearer(admin))).andExpect(status().isOk());

        Map<String, Object> row = latest(AuditActions.PERSONAL_DATA_VIEW, admin.getLoginId());
        assertThat(row).containsEntry("target_type", "USER").containsEntry("target_count", 2)
                .containsEntry("result", "SUCCESS");
        assertThat((String) row.get("target_ids")).contains(first.getLoginId()).contains(second.getLoginId());
        assertThat((String) row.get("detail")).contains("keyword=" + keyword);
    }

    // ---------------- 접근 거부 ----------------

    @Test
    void userOnAdminUrlIsAccessDeniedOnce() throws Exception {
        User user = createUser(UserRole.USER);
        mvc.perform(get("/api/admin/users").header(AUTHORIZATION, bearer(user))).andExpect(status().isForbidden());
        assertThat(latest(AuditActions.ACCESS_DENIED, user.getLoginId()))
                .containsEntry("result", "FAILURE").containsEntry("error_code", "A100")
                .containsEntry("detail", "GET /api/admin/users").containsEntry("actor_role", "USER");
        Long rows = jdbc.queryForObject("SELECT COUNT(*) FROM audit_log WHERE action = ? AND actor_login_id = ?",
                Long.class, AuditActions.ACCESS_DENIED, user.getLoginId());
        assertThat(rows).isEqualTo(1);
    }

    @Test
    void passwordChangeRequiredDenialIsNotRecorded() throws Exception {
        User admin = createUser(UserRole.ADMIN);
        String loginId = "pwc-" + UUID.randomUUID().toString().substring(0, 8);
        adminPost(admin, "", "{\"loginId\":\"%s\",\"name\":\"신규\",\"role\":\"USER\",\"password\":\"Create-1234!\"}"
                .formatted(loginId)).andExpect(status().isCreated());
        String token = "Bearer " + accessToken(login(loginId, "Create-1234!").andExpect(status().isOk()).andReturn());

        mvc.perform(get("/api/test/items").header(AUTHORIZATION, token)).andExpect(status().isForbidden());
        assertThat(AuditRows.latest(jdbc, AuditActions.ACCESS_DENIED, loginId)).isNull();
    }

    @Test
    void unauthenticatedIsNotRecorded() throws Exception {
        long before = AuditRows.count(jdbc);
        mvc.perform(get("/api/admin/users")).andExpect(status().isUnauthorized());
        assertThat(AuditRows.count(jdbc)).isEqualTo(before);
    }

    @Test
    void methodSecurityDenialIsRecorded() throws Exception {
        User user = createUser(UserRole.USER);
        mvc.perform(delete("/api/test/items/{id}", 1).header(AUTHORIZATION, bearer(user)))
                .andExpect(status().isForbidden());
        assertThat(latest(AuditActions.ACCESS_DENIED, user.getLoginId()))
                .containsEntry("result", "FAILURE").containsEntry("error_code", "A100")
                .containsEntry("detail", "DELETE /api/test/items/1");
    }

    // ---------------- 첨부 다운로드 · 배치 ----------------

    private long upload(User user) throws Exception {
        String body = mvc.perform(multipart("/api/files")
                        .file(new MockMultipartFile("file", "report.txt", "text/plain", "hello".getBytes(StandardCharsets.UTF_8)))
                        .header(AUTHORIZATION, bearer(user)))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        return ((Number) JsonPath.read(body, "$.data.id")).longValue();
    }

    private long runEcho(User admin) throws Exception {
        String json = mvc.perform(post("/api/admin/batch/test-echo?count=2").header(AUTHORIZATION, bearer(admin)))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        return ((Number) JsonPath.read(json, "$.data.executionId")).longValue();
    }

    @Test
    void fileDownloadRecorded() throws Exception {
        User owner = createUser(UserRole.USER);
        long id = upload(owner);
        mvc.perform(get("/api/files/{id}", id).header(AUTHORIZATION, bearer(owner))).andExpect(status().isOk());
        assertThat(latest(AuditActions.FILE_DOWNLOAD, owner.getLoginId()))
                .containsEntry("target_type", "ATTACHMENT").containsEntry("target_ids", String.valueOf(id))
                .containsEntry("result", "SUCCESS");
    }

    @Test
    void fileDownloadNotFoundRecorded() throws Exception {
        User owner = createUser(UserRole.USER);
        User other = createUser(UserRole.USER);
        long id = upload(owner);
        mvc.perform(get("/api/files/{id}", id).header(AUTHORIZATION, bearer(other))).andExpect(status().isNotFound());
        assertThat(latest(AuditActions.FILE_DOWNLOAD, other.getLoginId()))
                .containsEntry("target_ids", String.valueOf(id))
                .containsEntry("result", "FAILURE").containsEntry("error_code", "C404");
    }

    @Test
    void batchRunRecorded() throws Exception {
        User admin = createUser(UserRole.ADMIN);
        runEcho(admin);
        Map<String, Object> row = latest(AuditActions.BATCH_RUN, admin.getLoginId());
        assertThat(row).containsEntry("target_type", "BATCH_JOB").containsEntry("target_ids", "test-echo")
                .containsEntry("result", "SUCCESS");
        assertThat((String) row.get("detail")).contains("count=2");
    }

    @Test
    void batchRecoverOfFinishedExecutionRecordedAsFailure() throws Exception {
        User admin = createUser(UserRole.ADMIN);
        long id = runEcho(admin);
        mvc.perform(post("/api/admin/batch/executions/{id}/recover", id).header(AUTHORIZATION, bearer(admin)))
                .andExpect(status().isConflict());
        assertThat(latest(AuditActions.BATCH_RECOVER, admin.getLoginId()))
                .containsEntry("target_type", "BATCH_EXECUTION").containsEntry("target_ids", String.valueOf(id))
                .containsEntry("result", "FAILURE").containsEntry("error_code", "B002");
    }

    @Test
    void batchRecoverNotFoundRecorded() throws Exception {
        User admin = createUser(UserRole.ADMIN);
        mvc.perform(post("/api/admin/batch/executions/{id}/recover", Long.MAX_VALUE).header(AUTHORIZATION, bearer(admin)))
                .andExpect(status().isNotFound());
        assertThat(latest(AuditActions.BATCH_RECOVER, admin.getLoginId()))
                .containsEntry("target_ids", String.valueOf(Long.MAX_VALUE))
                .containsEntry("result", "FAILURE").containsEntry("error_code", "C404");
    }
}
