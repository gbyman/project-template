package com.project.template.common.audit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.http.HttpHeaders.AUTHORIZATION;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import com.project.template.ApiIntegrationTestBase;
import com.project.template.common.util.DateTimeUtils;
import com.project.template.support.AuditRows;
import com.project.template.user.User;
import com.project.template.user.UserRole;
import com.jayway.jsonpath.JsonPath;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;

/** 감사 로그 조회 · 무결성 확인 API (ADMIN) */
class AuditLogApiIntegrationTest extends ApiIntegrationTestBase {

    @Autowired
    JdbcTemplate jdbc;

    @Autowired
    AuditLogWriter writer;

    @Autowired
    AuditLogQueryService queryService;

    private User admin;
    private final LocalDate today = DateTimeUtils.today();

    @BeforeEach
    void setUp() {
        admin = createUser(UserRole.ADMIN);
    }

    private void write(String actor, String action, AuditResult result, String targetIds, String detail) {
        writer.write(new AuditEvent(null, actor, null, "127.0.0.1", null, action, "USER", targetIds, null, null,
                result, result == AuditResult.FAILURE ? "C001" : null, detail));
    }

    private String search(String query) throws Exception {
        return mvc.perform(get("/api/admin/audit-logs?" + query).header(AUTHORIZATION, bearer(admin)))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
    }

    private static List<Integer> ids(String json) {
        return JsonPath.read(json, "$.data.content[*].id");
    }

    private String verify(String query) throws Exception {
        return mvc.perform(get("/api/admin/audit-logs/verify?" + query).header(AUTHORIZATION, bearer(admin)))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
    }

    private String todayRange() {
        return "from=" + today + "&toExclusive=" + today.plusDays(1);
    }

    private long idOfDetail(String detail) {
        Long id = jdbc.queryForObject("SELECT id FROM audit_log WHERE detail = ?", Long.class, detail);
        assertThat(id).isNotNull();
        return id;
    }

    @Test
    void searchFiltersByActorActionResultAndPeriod() throws Exception {
        String actor = "aud-" + UUID.randomUUID().toString().substring(0, 8);
        write(actor, "TEST_A", AuditResult.SUCCESS, null, "1");
        write(actor, "TEST_A", AuditResult.FAILURE, null, "2");
        write(actor, "TEST_B", AuditResult.SUCCESS, null, "3");

        String json = search("actor=" + actor);
        assertThat((List<String>) JsonPath.read(json, "$.data.content[*].detail")).containsExactly("3", "2", "1");
        assertThat(ids(search("actor=" + actor + "&action=TEST_A"))).hasSize(2);
        String failures = search("actor=" + actor + "&result=FAILURE");
        assertThat(ids(failures)).hasSize(1);
        assertThat((List<String>) JsonPath.read(failures, "$.data.content[*].errorCode")).containsExactly("C001");

        assertThat(ids(search("actor=" + actor + "&" + todayRange()))).hasSize(3);
        assertThat(ids(search("actor=" + actor + "&from=" + today.minusDays(1) + "&toExclusive=" + today))).isEmpty();
        assertThat(ids(search("actor=" + actor + "&from=" + today.plusDays(1)))).isEmpty();
    }

    @Test
    void targetLikeEscapesWildcards() throws Exception {
        String actor = "aud-" + UUID.randomUUID().toString().substring(0, 8);
        write(actor, "TEST_T", AuditResult.SUCCESS, "a_b", "under");
        write(actor, "TEST_T", AuditResult.SUCCESS, "axb", "x");

        assertThat((List<String>) JsonPath.read(search("actor=" + actor + "&target=a_b"), "$.data.content[*].detail"))
                .containsExactly("under");
        assertThat(ids(search("actor=" + actor + "&target=%25"))).isEmpty();
        assertThat(ids(search("actor=" + actor + "&target=x"))).hasSize(1);
    }

    @Test
    void defaultPeriodIsLast7Days() throws Exception {
        String actor = "aud-" + UUID.randomUUID().toString().substring(0, 8);
        String inDetail = "d7-in-" + actor;
        String outDetail = "d7-out-" + actor;
        write(actor, "TEST_D", AuditResult.SUCCESS, null, inDetail);
        write(actor, "TEST_D", AuditResult.SUCCESS, null, outDetail);
        long inId = idOfDetail(inDetail);
        long outId = idOfDetail(outDetail);
        Object inOriginalAt = jdbc.queryForObject("SELECT occurred_at FROM audit_log WHERE id = ?", Object.class, inId);
        Object outOriginalAt = jdbc.queryForObject("SELECT occurred_at FROM audit_log WHERE id = ?", Object.class, outId);

        jdbc.execute("ALTER TABLE audit_log DISABLE TRIGGER USER");
        try {
            jdbc.update("UPDATE audit_log SET occurred_at = ? WHERE id = ?", today.minusDays(6).atStartOfDay(), inId);
            jdbc.update("UPDATE audit_log SET occurred_at = ? WHERE id = ?", today.minusDays(7).atTime(23, 59, 59), outId);

            assertThat(ids(search("actor=" + actor))).containsExactly((int) inId);
        } finally {
            jdbc.update("UPDATE audit_log SET occurred_at = ? WHERE id = ?", inOriginalAt, inId);
            jdbc.update("UPDATE audit_log SET occurred_at = ? WHERE id = ?", outOriginalAt, outId);
            jdbc.execute("ALTER TABLE audit_log ENABLE TRIGGER USER");
        }
    }

    @Test
    void rowShapeHasAllColumns() throws Exception {
        String actor = "aud-" + UUID.randomUUID().toString().substring(0, 8);
        write(actor, "TEST_S", AuditResult.FAILURE, "u1,u2", "keyword=x");
        String json = search("actor=" + actor);
        Map<String, Object> row = JsonPath.read(json, "$.data.content[0]");
        assertThat(row).containsEntry("actorLoginId", actor).containsEntry("action", "TEST_S")
                .containsEntry("targetType", "USER").containsEntry("targetIds", "u1,u2")
                .containsEntry("result", "FAILURE").containsEntry("errorCode", "C001")
                .containsEntry("clientIp", "127.0.0.1").containsEntry("detail", "keyword=x")
                .containsKeys("id", "occurredAt", "actorRole", "traceId", "targetCount", "reason");
        assertThat(row).doesNotContainKeys("hash", "prevHash");
    }

    @Test
    void viewIsAudited() throws Exception {
        search("actor=someone");
        Map<String, Object> row = AuditRows.latest(jdbc, AuditActions.AUDIT_LOG_VIEW, admin.getLoginId());
        assertThat(row).isNotNull().containsEntry("result", "SUCCESS");
        assertThat((String) row.get("detail")).contains("actor=someone");
    }

    @Test
    void userIs403() throws Exception {
        User user = createUser(UserRole.USER);
        mvc.perform(get("/api/admin/audit-logs").header(AUTHORIZATION, bearer(user))).andExpect(status().isForbidden());
        mvc.perform(get("/api/admin/audit-logs/verify").header(AUTHORIZATION, bearer(user))).andExpect(status().isForbidden());
    }

    @Test
    void verifyRangeOver31DaysIs400() throws Exception {
        mvc.perform(get("/api/admin/audit-logs/verify?from=2026-01-01&toExclusive=2026-02-02").header(AUTHORIZATION, bearer(admin)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error.code").value("C001"))
                .andExpect(jsonPath("$.error.fieldErrors[0].field").value("toExclusive"));
        mvc.perform(get("/api/admin/audit-logs/verify?from=2026-01-01&toExclusive=2026-02-01").header(AUTHORIZATION, bearer(admin)))
                .andExpect(status().isOk());
    }

    @ParameterizedTest
    @ValueSource(strings = {"2026-01-01", "2025-12-31"})
    void verifyRangeWithZeroOrNegativeLengthIs400(String end) throws Exception {
        mvc.perform(get("/api/admin/audit-logs/verify").header(AUTHORIZATION, bearer(admin))
                        .param("from", "2026-01-01").param("toExclusive", end))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error.code").value("C001"))
                .andExpect(jsonPath("$.error.fieldErrors[0].field").value("toExclusive"));
    }

    @Test
    void verifyRangeValidatesAfterApplyingTheDefaultStart() throws Exception {
        mvc.perform(get("/api/admin/audit-logs/verify").header(AUTHORIZATION, bearer(admin))
                        .param("toExclusive", today.minusDays(10).toString()))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error.fieldErrors[0].field").value("toExclusive"));
    }

    @Test
    void verifyEmptyRangeIsValid() throws Exception {
        String json = verify("from=2001-01-01&toExclusive=2001-01-02");
        assertThat((Integer) JsonPath.read(json, "$.data.checked")).isZero();
        assertThat((Boolean) JsonPath.read(json, "$.data.valid")).isTrue();
    }

    @Test
    void verifyValidChain() throws Exception {
        write("aud-v", "TEST_V", AuditResult.SUCCESS, null, "v-" + UUID.randomUUID());
        String json = verify(todayRange());
        assertThat((Boolean) JsonPath.read(json, "$.data.valid")).isTrue();
        assertThat((Integer) JsonPath.read(json, "$.data.checked")).isPositive();
        assertThat((Object) JsonPath.read(json, "$.data.firstBrokenId")).isNull();
    }

    @Test
    void verifyDetectsTamperedRow() throws Exception {
        String detail = "tamper-" + UUID.randomUUID();
        write("aud-t", "TEST_V", AuditResult.SUCCESS, null, detail);
        long id = idOfDetail(detail);
        jdbc.execute("ALTER TABLE audit_log DISABLE TRIGGER USER");
        try {
            jdbc.update("UPDATE audit_log SET detail = ? WHERE id = ?", detail + "-changed", id);
            String json = verify(todayRange());
            assertThat((Boolean) JsonPath.read(json, "$.data.valid")).isFalse();
            assertThat(((Number) JsonPath.read(json, "$.data.firstBrokenId")).longValue()).isEqualTo(id);
            assertThat(queryService.verifyAll().firstBrokenId()).isEqualTo(id);
        } finally {
            jdbc.update("UPDATE audit_log SET detail = ? WHERE id = ?", detail, id);
            jdbc.execute("ALTER TABLE audit_log ENABLE TRIGGER USER");
        }
        assertThat((Boolean) JsonPath.read(verify(todayRange()), "$.data.valid")).isTrue();
    }

    @Test
    void verifyDetectsDeletedRow() throws Exception {
        String prefix = "del-" + UUID.randomUUID();
        write("aud-d", "TEST_V", AuditResult.SUCCESS, null, prefix + "-a");
        write("aud-d", "TEST_V", AuditResult.SUCCESS, null, prefix + "-b");
        write("aud-d", "TEST_V", AuditResult.SUCCESS, null, prefix + "-c");
        long b = idOfDetail(prefix + "-b");
        long c = idOfDetail(prefix + "-c");
        Map<String, Object> saved = jdbc.queryForMap("SELECT * FROM audit_log WHERE id = ?", b);
        jdbc.execute("ALTER TABLE audit_log DISABLE TRIGGER USER");
        try {
            jdbc.update("DELETE FROM audit_log WHERE id = ?", b);
            String json = verify(todayRange());
            assertThat((Boolean) JsonPath.read(json, "$.data.valid")).isFalse();
            assertThat(((Number) JsonPath.read(json, "$.data.firstBrokenId")).longValue()).isEqualTo(c);
        } finally {
            jdbc.update("""
                    INSERT INTO audit_log (id, occurred_at, actor_id, actor_login_id, actor_role, client_ip, trace_id, action,
                                           target_type, target_ids, target_count, reason, result, error_code, detail,
                                           prev_hash, hash)
                    VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)""",
                    saved.get("id"), saved.get("occurred_at"), saved.get("actor_id"), saved.get("actor_login_id"),
                    saved.get("actor_role"), saved.get("client_ip"), saved.get("trace_id"), saved.get("action"),
                    saved.get("target_type"), saved.get("target_ids"), saved.get("target_count"), saved.get("reason"),
                    saved.get("result"), saved.get("error_code"), saved.get("detail"), saved.get("prev_hash"),
                    saved.get("hash"));
            jdbc.execute("ALTER TABLE audit_log ENABLE TRIGGER USER");
        }
        assertThat((Boolean) JsonPath.read(verify(todayRange()), "$.data.valid")).isTrue();
    }

    @Test
    void verifyIsAudited() throws Exception {
        verify(todayRange());
        Map<String, Object> row = AuditRows.latest(jdbc, AuditActions.AUDIT_LOG_VERIFY, admin.getLoginId());
        assertThat(row).isNotNull().containsEntry("result", "SUCCESS");
        assertThat((String) row.get("detail")).contains("from=" + today);
    }
}
