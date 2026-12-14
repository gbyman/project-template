package com.project.template.batch;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.not;
import static org.springframework.http.HttpHeaders.AUTHORIZATION;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

import com.project.template.ApiIntegrationTestBase;
import com.project.template.user.User;
import com.project.template.user.UserRole;
import com.jayway.jsonpath.JsonPath;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.batch.core.job.Job;
import org.springframework.batch.core.job.parameters.JobParametersBuilder;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.jdbc.core.JdbcTemplate;

/** 배치 실행 이력 (정기·수동 모두) - 검색·페이징·상세. MyBatis 로 Spring Batch 메타 테이블을 조회한다 */
class BatchHistoryIntegrationTest extends ApiIntegrationTestBase {

    @Autowired
    JdbcTemplate jdbcTemplate;

    @Autowired
    BatchJobRunner batchJobRunner;

    @Autowired
    @Qualifier("testEchoJob")
    Job testEchoJob;

    private User admin;

    @BeforeEach
    void setUp() {
        admin = createUser(UserRole.ADMIN);
    }

    private long runEcho(String count) throws Exception {
        String json = mvc.perform(post("/api/admin/batch/test-echo").param("count", count).header(AUTHORIZATION, bearer(admin)))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        return ((Number) JsonPath.read(json, "$.data.executionId")).longValue();
    }

    private String search(String query) throws Exception {
        return mvc.perform(get("/api/admin/batch/executions?" + query).header(AUTHORIZATION, bearer(admin)))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
    }

    private static List<Integer> ids(String json) {
        return JsonPath.read(json, "$.data.content[*].id");
    }

    private void setCreateTime(long executionId, LocalDateTime timestamp) {
        jdbcTemplate.update("UPDATE BATCH_JOB_EXECUTION SET CREATE_TIME = ? WHERE JOB_EXECUTION_ID = ?",
                timestamp, executionId);
    }

    @Test
    void listsExecutionWithParamsAndRequester() throws Exception {
        long id = runEcho("3");
        String json = search("jobName=testEchoJob&size=100");
        List<Map<String, Object>> rows = JsonPath.read(json, "$.data.content[?(@.id == " + id + ")]");
        assertThat(rows).hasSize(1);
        Map<String, Object> row = rows.get(0);
        assertThat(row).containsEntry("jobName", "testEchoJob").containsEntry("manualName", "test-echo")
                .containsEntry("status", "COMPLETED").containsEntry("exitCode", "COMPLETED")
                .containsEntry("requestedBy", admin.getLoginId())
                .containsEntry("parameters", Map.of("count", "3"));
        assertThat(((Number) row.get("elapsedMs")).longValue()).isGreaterThanOrEqualTo(0);
        assertThat(row.get("createTime")).isNotNull();
        assertThat(row.get("startTime")).isNotNull();
        assertThat(row.get("endTime")).isNotNull();
    }

    @Test
    void newestFirst() throws Exception {
        long first = runEcho("1");
        long second = runEcho("1");
        List<Integer> ids = ids(search("jobName=testEchoJob&size=100"));
        assertThat(ids).containsSubsequence((int) second, (int) first);
    }

    @Test
    void filtersByJobNameAndStatus() throws Exception {
        long id = runEcho("1");
        assertThat(ids(search("jobName=testEchoJob&status=FAILED&size=100"))).doesNotContain((int) id);
        assertThat(ids(search("jobName=testEchoJob&status=COMPLETED&size=100"))).contains((int) id);
        assertThat(ids(search("jobName=noticeArchiveJob&size=100"))).doesNotContain((int) id);
    }

    @Test
    void periodIsFromInclusiveToExclusive() throws Exception {
        long inside = runEcho("1");
        long boundary = runEcho("1");
        setCreateTime(inside, LocalDateTime.of(2001, 2, 3, 0, 0));
        setCreateTime(boundary, LocalDateTime.of(2001, 2, 4, 0, 0));

        String json = search("from=2001-02-03&toExclusive=2001-02-04");
        assertThat(ids(json)).containsExactly((int) inside);
        assertThat(((Number) JsonPath.read(json, "$.data.totalElements")).longValue()).isEqualTo(1);
    }

    @Test
    void pagesResults() throws Exception {
        long a = runEcho("1");
        long b = runEcho("1");
        setCreateTime(a, LocalDateTime.of(2001, 3, 5, 10, 0));
        setCreateTime(b, LocalDateTime.of(2001, 3, 5, 11, 0));
        String json = search("from=2001-03-05&toExclusive=2001-03-06&page=1&size=1");
        assertThat(ids(json)).containsExactly((int) a);
        assertThat(((Number) JsonPath.read(json, "$.data.totalElements")).longValue()).isEqualTo(2);
        assertThat(((Number) JsonPath.read(json, "$.data.totalPages")).intValue()).isEqualTo(2);
    }

    @Test
    void invalidStatusIs400() throws Exception {
        mvc.perform(get("/api/admin/batch/executions?status=NOPE").header(AUTHORIZATION, bearer(admin)))
                .andExpect(status().isBadRequest());
    }

    @Test
    void detailHasStepCounts() throws Exception {
        long id = runEcho("1");
        mvc.perform(get("/api/admin/batch/executions/{id}", id).header(AUTHORIZATION, bearer(admin)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.execution.id").value(id))
                .andExpect(jsonPath("$.data.execution.parameters.count").value("1"))
                .andExpect(jsonPath("$.data.lastUpdated").isNotEmpty())
                .andExpect(jsonPath("$.data.steps[0].name").value("testEchoStep"))
                .andExpect(jsonPath("$.data.steps[0].status").value("COMPLETED"))
                .andExpect(jsonPath("$.data.steps[0].commitCount").value(1))
                .andExpect(jsonPath("$.data.steps[0].readCount").value(0));
        mvc.perform(get("/api/admin/batch/executions/{id}", Long.MAX_VALUE).header(AUTHORIZATION, bearer(admin)))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.error.code").value("C404"));
    }

    @Test
    void jobNamesIncludeExecutedJobs() throws Exception {
        runEcho("1");
        mvc.perform(get("/api/admin/batch/job-names").header(AUTHORIZATION, bearer(admin)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data", hasItem("testEchoJob")))
                .andExpect(jsonPath("$.data", not(hasItem("noSuchJob"))));
    }

    @Test
    void scheduledRunHasNoRequester() throws Exception {
        long id = batchJobRunner.run(testEchoJob, new JobParametersBuilder().addLong("count", 7L)).executionId();
        mvc.perform(get("/api/admin/batch/executions/{id}", id).header(AUTHORIZATION, bearer(admin)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.execution.requestedBy").doesNotExist())
                .andExpect(jsonPath("$.data.execution.parameters.count").value("7"));
    }

    /** 이력의 requestedBy 서브쿼리·파라미터 조회가 실행 수에 비례해 느려지지 않도록 (Spring Batch 스키마에는 인덱스가 없다) */
    @Test
    void paramsTableIsIndexedByExecutionId() {
        String sql = Boolean.getBoolean("test.oracle")
                ? "SELECT COUNT(*) FROM user_ind_columns WHERE table_name = 'BATCH_JOB_EXECUTION_PARAMS' "
                    + "AND column_name = 'JOB_EXECUTION_ID' AND column_position = 1"
                : "SELECT COUNT(*) FROM pg_indexes WHERE tablename = 'batch_job_execution_params' AND indexdef ILIKE '%(job_execution_id%'";
        Integer count = jdbcTemplate.queryForObject(sql, Integer.class);
        assertThat(count).isGreaterThanOrEqualTo(1);
    }

    @Test
    void userIs403() throws Exception {
        User user = createUser(UserRole.USER);
        mvc.perform(get("/api/admin/batch/executions").header(AUTHORIZATION, bearer(user)))
                .andExpect(status().isForbidden());
        mvc.perform(get("/api/admin/batch/job-names").header(AUTHORIZATION, bearer(user)))
                .andExpect(status().isForbidden());
    }
}
