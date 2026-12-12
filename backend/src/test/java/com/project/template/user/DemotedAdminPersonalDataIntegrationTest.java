package com.project.template.user;

import static org.springframework.http.HttpHeaders.AUTHORIZATION;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;

import com.project.template.ApiIntegrationTestBase;
import com.project.template.common.audit.AccessReason;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * 강등·사용 중지된 관리자는 남은 access token(최대 TTL)으로 개인정보를 조회·다운로드할 수 없다.
 * 토큰의 역할만 믿지 않고 DB 의 현재 상태로 다시 확인한다 (ActiveAdminGuard).
 */
class DemotedAdminPersonalDataIntegrationTest extends ApiIntegrationTestBase {

    @Autowired
    JdbcTemplate jdbc;

    /** ADMIN 으로 토큰을 받은 뒤 DB 에서 강등 (토큰에는 여전히 ADMIN) */
    private String demotedAdminToken() {
        User admin = createUser(UserRole.ADMIN);
        String token = bearer(admin);
        jdbc.update("UPDATE users SET role = 'USER' WHERE id = ?", admin.getId());
        return token;
    }

    private String disabledAdminToken() {
        User admin = createUser(UserRole.ADMIN);
        String token = bearer(admin);
        jdbc.update("UPDATE users SET enabled = false WHERE id = ?", admin.getId());
        return token;
    }

    @Test
    void demotedAdminCannotListUsers() throws Exception {
        mvc.perform(get("/api/admin/users").header(AUTHORIZATION, demotedAdminToken())).andExpect(status().isForbidden());
    }

    @Test
    void disabledAdminCannotDownloadTheUserExcel() throws Exception {
        mvc.perform(get("/api/admin/users/excel").header(AUTHORIZATION, disabledAdminToken())
                        .header(AccessReason.HEADER, URLEncoder.encode("월간 점검", StandardCharsets.UTF_8)))
                .andExpect(status().isUnauthorized());   // 사용 중지된 계정의 토큰은 인증(세션 검사)에서 거부
    }

    @Test
    void demotedAdminCannotReadAuditLogs() throws Exception {
        mvc.perform(get("/api/admin/audit-logs").header(AUTHORIZATION, demotedAdminToken()))
                .andExpect(status().isForbidden());
    }
}
