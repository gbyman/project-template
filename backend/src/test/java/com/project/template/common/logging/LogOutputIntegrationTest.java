package com.project.template.common.logging;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.http.HttpHeaders.AUTHORIZATION;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.Arrays;

import com.project.template.ApiIntegrationTestBase;
import com.project.template.user.User;
import com.project.template.user.UserRole;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.slf4j.LoggerFactory;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;

/** 텍스트 로그(비 prod 프로필) 출력 - 실제 logback-spring.xml 패턴으로 확인한다 */
@ExtendWith(OutputCaptureExtension.class)
class LogOutputIntegrationTest extends ApiIntegrationTestBase {

    @Test
    void accessLogLineCarriesTheUserId(CapturedOutput output) throws Exception {
        User user = createUser(UserRole.USER);
        mvc.perform(get("/api/auth/me").header(AUTHORIZATION, bearer(user)));

        String line = Arrays.stream(output.getAll().split("\\R"))
                .filter(l -> l.contains("[REQ] GET /api/auth/me")).findFirst().orElseThrow();
        assertThat(line).contains("[" + user.getLoginId() + "]");
    }

    @Test
    void stackTracesAreMaskedLikeMessages(CapturedOutput output) {
        LoggerFactory.getLogger("test.masking").error("boom",
                new IllegalStateException("Key (email)=(hong.gildong@test.co.kr) already exists"));

        assertThat(output.getAll()).doesNotContain("hong.gildong@test.co.kr").contains("@test.co.kr");
    }

    @Test
    void requestValuesInErrorLogsCannotForgeLogLines(CapturedOutput output) throws Exception {
        // 경로의 개행은 Spring Security 방화벽이 막는다 - 쿼리 파라미터의 타입 불일치 값은 로그까지 온다
        User admin = createUser(UserRole.ADMIN);
        mvc.perform(get("/api/admin/audit-logs/verify").param("from", "x\nFORGED-LINE INFO")
                        .header(AUTHORIZATION, bearer(admin)))
                .andExpect(status().isBadRequest());

        String[] lines = output.getAll().split("\\R");
        assertThat(Arrays.stream(lines).filter(l -> l.contains("[TypeMismatch]") && l.contains("FORGED-LINE INFO")))
                .isNotEmpty();
        assertThat(Arrays.stream(lines).filter(l -> l.startsWith("FORGED-LINE"))).isEmpty();
    }
}
