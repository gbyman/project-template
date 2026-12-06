package com.project.template.common.audit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.http.HttpHeaders.AUTHORIZATION;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.nio.charset.StandardCharsets;
import java.util.Map;

import com.project.template.ApiIntegrationTestBase;
import com.project.template.support.AuditRows;
import com.project.template.user.User;
import com.project.template.user.UserRole;
import com.jayway.jsonpath.JsonPath;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockMultipartFile;

/** 첨부 다운로드 · 배치 실행/정리 감사 기록 */
class AuditOperationsIntegrationTest extends ApiIntegrationTestBase {

    @Autowired
    JdbcTemplate jdbc;

    private Map<String, Object> latest(String action, User actor) {
        Map<String, Object> row = AuditRows.latest(jdbc, action, actor.getLoginId());
        assertThat(row).as("audit row %s", action).isNotNull();
        return row;
    }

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
        assertThat(latest(AuditActions.FILE_DOWNLOAD, owner))
                .containsEntry("target_type", "ATTACHMENT").containsEntry("target_ids", String.valueOf(id))
                .containsEntry("result", "SUCCESS");
    }

    @Test
    void fileDownloadNotFoundRecorded() throws Exception {
        User owner = createUser(UserRole.USER);
        User other = createUser(UserRole.USER);
        long id = upload(owner);
        mvc.perform(get("/api/files/{id}", id).header(AUTHORIZATION, bearer(other))).andExpect(status().isNotFound());
        assertThat(latest(AuditActions.FILE_DOWNLOAD, other))
                .containsEntry("target_ids", String.valueOf(id))
                .containsEntry("result", "FAILURE").containsEntry("error_code", "C404");
    }

    @Test
    void batchRunRecorded() throws Exception {
        User admin = createUser(UserRole.ADMIN);
        runEcho(admin);
        Map<String, Object> row = latest(AuditActions.BATCH_RUN, admin);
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
        assertThat(latest(AuditActions.BATCH_RECOVER, admin))
                .containsEntry("target_type", "BATCH_EXECUTION").containsEntry("target_ids", String.valueOf(id))
                .containsEntry("result", "FAILURE").containsEntry("error_code", "B002");
    }

    @Test
    void batchRecoverNotFoundRecorded() throws Exception {
        User admin = createUser(UserRole.ADMIN);
        mvc.perform(post("/api/admin/batch/executions/{id}/recover", Long.MAX_VALUE).header(AUTHORIZATION, bearer(admin)))
                .andExpect(status().isNotFound());
        assertThat(latest(AuditActions.BATCH_RECOVER, admin))
                .containsEntry("target_ids", String.valueOf(Long.MAX_VALUE))
                .containsEntry("result", "FAILURE").containsEntry("error_code", "C404");
    }
}
