package com.project.template.user;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.http.HttpHeaders.AUTHORIZATION;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.io.ByteArrayInputStream;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import com.project.template.ApiIntegrationTestBase;
import com.project.template.common.audit.AccessReason;
import com.project.template.common.audit.AuditActions;
import com.project.template.support.AuditRows;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;

/** 사용자 목록 엑셀 = 개인정보 다운로드 - 사유 필수, 감사 기록 (사유·건수) */
class UserExcelIntegrationTest extends ApiIntegrationTestBase {

    private static final String REASON = "%EC%A0%90%EA%B2%80";   // "점검"

    @Autowired
    JdbcTemplate jdbc;

    private User saveUser(String loginId) {
        return userRepository.save(new User(loginId, passwordEncoder.encode(DEFAULT_PASSWORD), "엑셀대상",
                loginId + "@example.com", "010-1111-2222", UserRole.USER));
    }

    @Test
    void excelWithReasonDownloadsAndRecords() throws Exception {
        User admin = createUser(UserRole.ADMIN);
        String keyword = "xl-" + UUID.randomUUID().toString().substring(0, 8);
        saveUser(keyword + "-1");
        saveUser(keyword + "-2");

        var response = mvc.perform(get("/api/admin/users/excel?keyword=" + keyword)
                        .header(AUTHORIZATION, bearer(admin)).header(AccessReason.HEADER, REASON))
                .andExpect(status().isOk())
                .andReturn().getResponse();

        assertThat(response.getContentType()).startsWith("application/vnd.openxmlformats-officedocument.spreadsheetml.sheet");
        assertThat(response.getHeader("Content-Disposition")).contains(".xlsx");
        try (XSSFWorkbook wb = new XSSFWorkbook(new ByteArrayInputStream(response.getContentAsByteArray()))) {
            var sheet = wb.getSheetAt(0);
            List<String> header = new ArrayList<>();
            sheet.getRow(0).forEach(c -> header.add(c.getStringCellValue()));
            assertThat(header).containsExactly("아이디", "이름", "이메일", "역할", "상태", "등록일시");
            assertThat(sheet.getLastRowNum()).isEqualTo(2);
            Row first = sheet.getRow(1);
            assertThat(first.getCell(0).getStringCellValue()).startsWith(keyword);
            assertThat(first.getCell(4).getStringCellValue()).isEqualTo("사용");
            // 전화번호는 내려가지 않는다
            sheet.forEach(r -> r.forEach(c -> assertThat(c.toString()).doesNotContain("010-1111-2222")));
        }

        Map<String, Object> row = AuditRows.latest(jdbc, AuditActions.PERSONAL_DATA_DOWNLOAD, admin.getLoginId());
        assertThat(row).isNotNull()
                .containsEntry("reason", "점검").containsEntry("target_count", 2)
                .containsEntry("target_type", "USER").containsEntry("result", "SUCCESS");
        assertThat(row.get("target_ids")).isNull();
        assertThat((String) row.get("detail")).contains("keyword=" + keyword);
    }

    @Test
    void excelWithoutReasonIs400AndRecorded() throws Exception {
        User admin = createUser(UserRole.ADMIN);
        mvc.perform(get("/api/admin/users/excel").header(AUTHORIZATION, bearer(admin)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error.code").value("C001"))
                .andExpect(jsonPath("$.error.fieldErrors[0].field").value("reason"));

        Map<String, Object> row = AuditRows.latest(jdbc, AuditActions.PERSONAL_DATA_DOWNLOAD, admin.getLoginId());
        assertThat(row).isNotNull().containsEntry("result", "FAILURE").containsEntry("error_code", "C001");
    }

    @Test
    void excelWithOnlyControlsInReasonIs400AndRecorded() throws Exception {
        User admin = createUser(UserRole.ADMIN);
        String reason = URLEncoder.encode("\u0001", StandardCharsets.UTF_8);
        mvc.perform(get("/api/admin/users/excel")
                        .header(AUTHORIZATION, bearer(admin)).header(AccessReason.HEADER, reason))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error.code").value("C001"))
                .andExpect(jsonPath("$.error.fieldErrors[0].field").value("reason"));

        assertThat(AuditRows.latest(jdbc, AuditActions.PERSONAL_DATA_DOWNLOAD, admin.getLoginId()))
                .containsEntry("result", "FAILURE").containsEntry("error_code", "C001").containsEntry("reason", null);
    }

    @Test
    void excelRecordsAll500CodePointsOfAnAcceptedReason() throws Exception {
        User admin = createUser(UserRole.ADMIN);
        String reason = "가".repeat(499) + "🙂";
        mvc.perform(get("/api/admin/users/excel").header(AUTHORIZATION, bearer(admin))
                        .header(AccessReason.HEADER, URLEncoder.encode(reason, StandardCharsets.UTF_8)))
                .andExpect(status().isOk());

        assertThat(AuditRows.latest(jdbc, AuditActions.PERSONAL_DATA_DOWNLOAD, admin.getLoginId()))
                .containsEntry("result", "SUCCESS").containsEntry("reason", reason);
    }

    @Test
    void excelIsAdminOnly() throws Exception {
        User user = createUser(UserRole.USER);
        mvc.perform(get("/api/admin/users/excel").header(AUTHORIZATION, bearer(user)).header(AccessReason.HEADER, REASON))
                .andExpect(status().isForbidden());
    }
}
