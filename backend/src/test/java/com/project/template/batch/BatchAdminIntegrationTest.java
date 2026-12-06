package com.project.template.batch;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;
import static org.springframework.http.HttpHeaders.AUTHORIZATION;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Duration;

import com.project.template.ApiIntegrationTestBase;
import com.project.template.user.User;
import com.project.template.user.UserRole;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * 배치 수동 실행 API - 등록된 ManualBatchJob 만 이름으로 실행한다.
 * 테스트 전용 Job "test-echo" (support/TestBatchJobConfig) 로 검증한다.
 */
class BatchAdminIntegrationTest extends ApiIntegrationTestBase {

    @Autowired
    JdbcTemplate jdbcTemplate;

    private User admin;

    @BeforeEach
    void setUp() {
        admin = createUser(UserRole.ADMIN);
    }

    @Test
    void runsRegisteredJob() throws Exception {
        mvc.perform(post("/api/admin/batch/test-echo").header(AUTHORIZATION, bearer(admin)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.jobName").value("testEchoJob"))
                .andExpect(jsonPath("$.data.status").value("COMPLETED"));
    }

    @Test
    void unknownJob_is404() throws Exception {
        mvc.perform(post("/api/admin/batch/no-such-job").header(AUTHORIZATION, bearer(admin)))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.error.code").value("C404"));
    }

    @Test
    void invalidParams_is400() throws Exception {
        mvc.perform(post("/api/admin/batch/test-echo").param("count", "abc").header(AUTHORIZATION, bearer(admin)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error.code").value("C001"));
    }

    @Test
    void asyncRun_is202() throws Exception {
        mvc.perform(post("/api/admin/batch/test-echo/async").header(AUTHORIZATION, bearer(admin)))
                .andExpect(status().isAccepted())
                .andExpect(jsonPath("$.success").value(true));

        // 이 요청이 시작한 실행의 완료를 기다려, 다음 테스트가 같은 Job 을 사용할 수 있게 한다.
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
    void asyncRunWithInvalidParams_is400NotAccepted() throws Exception {
        mvc.perform(post("/api/admin/batch/test-echo/async").param("count", "0").header(AUTHORIZATION, bearer(admin)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error.code").value("C001"));
    }

    @Test
    void asyncUnknownJob_is404() throws Exception {
        mvc.perform(post("/api/admin/batch/no-such-job/async").header(AUTHORIZATION, bearer(admin)))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.error.code").value("C404"));
    }
}
