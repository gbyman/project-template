package com.project.template.batch;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;
import static org.springframework.http.HttpHeaders.AUTHORIZATION;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import javax.sql.DataSource;

import com.project.template.ApiIntegrationTestBase;
import com.project.template.common.audit.AuditActions;
import com.project.template.support.AuditRows;
import com.project.template.support.TestBatchGate;
import com.project.template.user.User;
import com.jayway.jsonpath.JsonPath;
import com.project.template.user.UserRole;
import org.junit.jupiter.api.Test;
import org.springframework.batch.core.BatchStatus;
import org.springframework.batch.core.job.JobExecution;
import org.springframework.batch.core.job.JobInstance;
import org.springframework.batch.core.job.parameters.JobParameters;
import org.springframework.batch.core.job.parameters.JobParametersBuilder;
import org.springframework.batch.core.repository.JobRepository;
import org.springframework.batch.infrastructure.item.ExecutionContext;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * 배치 실행 보강 - 선언한 입력값 목록, 요청자 DB 확인, 같은 배치 중복 실행 409, 요청자 기록, 멈춘 실행 정리.
 * 테스트 배치: test-echo(선언), test-legacy(직접 구현), test-block(문이 열릴 때까지 실행 중), test-recover(정리 전용)
 */
class BatchRunIntegrationTest extends ApiIntegrationTestBase {

    @Autowired
    JobRepository jobRepository;

    @Autowired
    JdbcTemplate jdbcTemplate;

    @Autowired
    DataSource dataSource;

    private String jobsJson(User admin) throws Exception {
        return mvc.perform(get("/api/admin/batch/jobs").header(AUTHORIZATION, bearer(admin)))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
    }

    private boolean running(User admin, String name) throws Exception {
        List<Boolean> flags = JsonPath.read(jobsJson(admin), "$.data[?(@.name == '" + name + "')].running");
        return flags.get(0);
    }

    /** 서버가 배치 도중 죽은 것처럼 STARTED 로 남은 실행을 만든다 */
    private JobExecution stuckExecution(String jobName) {
        JobParameters params = new JobParametersBuilder().addString("stuck", UUID.randomUUID().toString()).toJobParameters();
        JobInstance instance = jobRepository.createJobInstance(jobName, params);
        JobExecution execution = jobRepository.createJobExecution(instance, params, new ExecutionContext());
        execution.setStatus(BatchStatus.STARTED);
        execution.setStartTime(LocalDateTime.now().minusHours(1));
        jobRepository.update(execution);
        return execution;
    }

    @Test
    void runsRegisteredJobAndRejectsUnknownJob() throws Exception {
        User admin = createUser(UserRole.ADMIN);
        mvc.perform(post("/api/admin/batch/test-echo").header(AUTHORIZATION, bearer(admin)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.jobName").value("testEchoJob"))
                .andExpect(jsonPath("$.data.status").value("COMPLETED"));

        mvc.perform(post("/api/admin/batch/no-such-job").header(AUTHORIZATION, bearer(admin)))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.error.code").value("C404"));
    }

    @Test
    void asyncRun_returns202AndCompletesInBackground() throws Exception {
        User admin = createUser(UserRole.ADMIN);
        mvc.perform(post("/api/admin/batch/test-echo/async").header(AUTHORIZATION, bearer(admin)))
                .andExpect(status().isAccepted())
                .andExpect(jsonPath("$.success").value(true));

        await().atMost(Duration.ofSeconds(10)).untilAsserted(() -> assertThat(jdbcTemplate.queryForList("""
                SELECT e.STATUS
                  FROM BATCH_JOB_EXECUTION e
                  JOIN BATCH_JOB_INSTANCE i ON i.JOB_INSTANCE_ID = e.JOB_INSTANCE_ID
                  JOIN BATCH_JOB_EXECUTION_PARAMS p ON p.JOB_EXECUTION_ID = e.JOB_EXECUTION_ID
                 WHERE i.JOB_NAME = 'testEchoJob'
                   AND p.PARAMETER_NAME = 'requestedBy'
                   AND p.PARAMETER_VALUE = ?
                """, String.class, admin.getLoginId())).containsExactly("COMPLETED"));
    }

    @Test
    void asyncRunValidatesJobAndParamsSynchronously() throws Exception {
        User admin = createUser(UserRole.ADMIN);
        mvc.perform(post("/api/admin/batch/test-echo/async").param("count", "0").header(AUTHORIZATION, bearer(admin)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error.code").value("C001"));
        mvc.perform(post("/api/admin/batch/no-such-job/async").header(AUTHORIZATION, bearer(admin)))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.error.code").value("C404"));
    }

    @Test
    void listsJobsWithDeclaredParameters() throws Exception {
        User admin = createUser(UserRole.ADMIN);
        String json = jobsJson(admin);
        List<Map<String, Object>> echo = JsonPath.read(json, "$.data[?(@.name == 'test-echo')]");
        assertThat(echo).hasSize(1);
        assertThat(echo.get(0)).containsEntry("jobName", "testEchoJob").containsEntry("running", false)
                .containsEntry("label", "test-echo").containsEntry("description", "");
        List<Map<String, Object>> params = JsonPath.read(json, "$.data[?(@.name == 'test-echo')].parameters[0]");
        Map<String, Object> count = params.get(0);
        assertThat(count).containsEntry("name", "count").containsEntry("type", "LONG").containsEntry("required", false)
                .containsEntry("defaultValue", "1").containsEntry("min", 1).containsEntry("max", null);
        List<String> names = JsonPath.read(json, "$.data[*].name");
        assertThat(names).isSorted();
    }

    @Test
    void declaredParamErrorHasField() throws Exception {
        User admin = createUser(UserRole.ADMIN);
        mvc.perform(post("/api/admin/batch/test-echo").param("count", "0").header(AUTHORIZATION, bearer(admin)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error.code").value("C001"))
                .andExpect(jsonPath("$.error.fieldErrors[0].field").value("count"))
                .andExpect(jsonPath("$.error.fieldErrors[0].reason").value("1 이상이어야 합니다."));
    }

    @Test
    void failedJobIsAuditedAsFailure() throws Exception {
        User admin = createUser(UserRole.ADMIN);
        mvc.perform(post("/api/admin/batch/test-fail").header(AUTHORIZATION, bearer(admin)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("FAILED"));

        assertThat(AuditRows.latest(jdbcTemplate, AuditActions.BATCH_RUN, admin.getLoginId()))
                .containsEntry("result", "FAILURE").containsEntry("error_code", "B003");
    }

    @Test
    void legacyJobStillRuns() throws Exception {
        User admin = createUser(UserRole.ADMIN);
        mvc.perform(post("/api/admin/batch/test-legacy").param("legacy", "x").header(AUTHORIZATION, bearer(admin)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("COMPLETED"));
    }

    @Test
    void overlappingRegistrationIs409EvenBeforeExecutionExists() throws Exception {
        User admin = createUser(UserRole.ADMIN);
        boolean oracle = Boolean.getBoolean("test.oracle");
        if (oracle) {
            jdbcTemplate.update("MERGE INTO batch_launch_guard g USING (SELECT ? AS name FROM dual) s "
                    + "ON (g.job_name = s.name) WHEN NOT MATCHED THEN INSERT (job_name) VALUES (s.name)", "testEchoJob");
        }
        // 다른 서버가 같은 Job 의 등록 락을 확보했지만 아직 STARTING 행을 쓰지 않은 상태를 재현한다.
        try (Connection connection = dataSource.getConnection()) {
            connection.setAutoCommit(false);
            try (PreparedStatement lock = connection.prepareStatement(
                    oracle ? "SELECT 1 FROM batch_launch_guard WHERE job_name = ? FOR UPDATE NOWAIT"
                    : Boolean.getBoolean("test.mysql")
                            ? "SELECT GET_LOCK(SHA2(CONCAT(DATABASE(), ':', ?), 256), 0)"
                            : "SELECT pg_try_advisory_xact_lock(hashtextextended(?, 0))")) {
                lock.setString(1, oracle ? "testEchoJob" : "batch-job:testEchoJob");
                try (ResultSet result = lock.executeQuery()) {
                    assertThat(result.next()).isTrue();
                    assertThat(result.getBoolean(1)).isTrue();
                }
                assertThat(jobRepository.findRunningJobExecutions("testEchoJob")).isEmpty();
                mvc.perform(post("/api/admin/batch/test-echo/async").header(AUTHORIZATION, bearer(admin)))
                        .andExpect(status().isConflict())
                        .andExpect(jsonPath("$.error.code").value("B001"));
                mvc.perform(post("/api/admin/batch/test-legacy").header(AUTHORIZATION, bearer(admin)))
                        .andExpect(status().isConflict())
                        .andExpect(jsonPath("$.error.code").value("B001"));
            } finally {
                connection.rollback();
                if (Boolean.getBoolean("test.mysql")) {
                    try (var release = connection.createStatement()) {
                        release.execute("SELECT RELEASE_LOCK(SHA2(CONCAT(DATABASE(), ':batch-job:testEchoJob'), 256))");
                    }
                }
            }
        }
        mvc.perform(post("/api/admin/batch/test-echo").header(AUTHORIZATION, bearer(admin)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("COMPLETED"));
    }

    @Test
    void runningJobIs409() throws Exception {
        User admin = createUser(UserRole.ADMIN);
        String authorization = bearer(admin);
        TestBatchGate.reset();
        try (var requests = Executors.newVirtualThreadPerTaskExecutor()) {
            var start = new CyclicBarrier(2);
            Callable<Integer> launch = () -> {
                start.await(10, TimeUnit.SECONDS);
                return mvc.perform(post("/api/admin/batch/test-block/async").header(AUTHORIZATION, authorization))
                        .andReturn().getResponse().getStatus();
            };
            var first = requests.submit(launch);
            var second = requests.submit(launch);
            assertThat(List.of(first.get(10, TimeUnit.SECONDS), second.get(10, TimeUnit.SECONDS)))
                    .containsExactlyInAnyOrder(202, 409);
            long deadline = System.currentTimeMillis() + 10_000;
            while (!running(admin, "test-block")) {
                assertThat(System.currentTimeMillis()).as("test-block 이 실행 중이 되어야 한다").isLessThan(deadline);
                Thread.sleep(100);
            }
            mvc.perform(post("/api/admin/batch/test-block/async").header(AUTHORIZATION, bearer(admin)))
                    .andExpect(status().isConflict())
                    .andExpect(jsonPath("$.error.code").value("B001"));
            mvc.perform(post("/api/admin/batch/test-block").header(AUTHORIZATION, bearer(admin)))
                    .andExpect(status().isConflict())
                    .andExpect(jsonPath("$.error.code").value("B001"));
        } finally {
            TestBatchGate.open();
        }
        long deadline = System.currentTimeMillis() + 10_000;
        while (running(admin, "test-block") && System.currentTimeMillis() < deadline) {
            Thread.sleep(100);
        }
    }

    @Test
    void recordsRequestedByAsNonIdentifying() throws Exception {
        User admin = createUser(UserRole.ADMIN);
        String json = mvc.perform(post("/api/admin/batch/test-echo").param("count", "2").header(AUTHORIZATION, bearer(admin)))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        long executionId = ((Number) JsonPath.read(json, "$.data.executionId")).longValue();
        Map<String, Object> row = jdbcTemplate.queryForMap(
                "SELECT PARAMETER_VALUE, IDENTIFYING FROM BATCH_JOB_EXECUTION_PARAMS WHERE JOB_EXECUTION_ID = ? AND PARAMETER_NAME = 'requestedBy'",
                executionId);
        assertThat(row.get("PARAMETER_VALUE")).isEqualTo(admin.getLoginId());
        assertThat(row.get("IDENTIFYING").toString()).isEqualTo("N");
    }

    @Test
    void recoverStuckExecutionAllowsRunAgain() throws Exception {
        User admin = createUser(UserRole.ADMIN);
        JobExecution stuck = stuckExecution("testRecoverJob");

        mvc.perform(post("/api/admin/batch/test-recover").header(AUTHORIZATION, bearer(admin)))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.error.code").value("B001"));

        mvc.perform(post("/api/admin/batch/executions/{id}/recover", stuck.getId()).header(AUTHORIZATION, bearer(admin)))
                .andExpect(status().isOk());

        JobExecution recovered = jobRepository.getJobExecution(stuck.getId());
        assertThat(recovered.getStatus()).isEqualTo(BatchStatus.FAILED);
        assertThat(recovered.getEndTime()).isNotNull();

        mvc.perform(post("/api/admin/batch/test-recover").header(AUTHORIZATION, bearer(admin)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("COMPLETED"));
    }

    @Test
    void recoverFinishedExecutionIs409() throws Exception {
        User admin = createUser(UserRole.ADMIN);
        String json = mvc.perform(post("/api/admin/batch/test-echo").header(AUTHORIZATION, bearer(admin)))
                .andReturn().getResponse().getContentAsString();
        long executionId = ((Number) JsonPath.read(json, "$.data.executionId")).longValue();

        mvc.perform(post("/api/admin/batch/executions/{id}/recover", executionId).header(AUTHORIZATION, bearer(admin)))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.error.code").value("B002"));
        mvc.perform(post("/api/admin/batch/executions/{id}/recover", Long.MAX_VALUE).header(AUTHORIZATION, bearer(admin)))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.error.code").value("C404"));
    }

    @Test
    void demotedAdminTokenCannotRunBatch() throws Exception {
        User admin = createUser(UserRole.ADMIN);
        String token = bearer(admin);
        User reloaded = userRepository.findById(admin.getId()).orElseThrow();
        reloaded.changeRole(UserRole.USER);   // 세션 버전이 올라 예전 토큰은 인증에서 401
        userRepository.save(reloaded);

        mvc.perform(post("/api/admin/batch/test-echo").header(AUTHORIZATION, token))
                .andExpect(status().isUnauthorized());
        mvc.perform(post("/api/admin/batch/test-echo/async").header(AUTHORIZATION, token))
                .andExpect(status().isUnauthorized());
        mvc.perform(post("/api/admin/batch/executions/{id}/recover", 1L).header(AUTHORIZATION, token))
                .andExpect(status().isUnauthorized());
        mvc.perform(get("/api/admin/batch/jobs").header(AUTHORIZATION, token))
                .andExpect(status().isUnauthorized());   // 조회도 - 예전 토큰 자체가 무효
    }

    @Test
    void userIs403() throws Exception {
        User user = createUser(UserRole.USER);
        mvc.perform(get("/api/admin/batch/jobs").header(AUTHORIZATION, bearer(user)))
                .andExpect(status().isForbidden());
        mvc.perform(post("/api/admin/batch/test-echo").header(AUTHORIZATION, bearer(user)))
                .andExpect(status().isForbidden());
    }
}
