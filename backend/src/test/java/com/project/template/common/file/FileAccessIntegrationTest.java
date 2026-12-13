package com.project.template.common.file;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.http.HttpHeaders.AUTHORIZATION;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.nio.charset.StandardCharsets;

import com.jayway.jsonpath.JsonPath;
import com.project.template.ApiIntegrationTestBase;
import com.project.template.user.User;
import com.project.template.user.UserRole;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.mock.web.MockMultipartFile;

/** 첨부파일 다운로드 권한: 업로더 본인 / ADMIN 만. 그 외에는 존재 여부도 숨긴다(404). */
class FileAccessIntegrationTest extends ApiIntegrationTestBase {

    /** 업무 규칙 예시: 이름이 "public-" 으로 시작하는 첨부는 로그인 사용자 누구나 */
    @TestConfiguration
    static class PublicPrefixPolicy {
        @Bean
        AttachmentAccessPolicy publicPrefixPolicy() {
            return attachment -> attachment.getOriginalName().startsWith("public-");
        }
    }

    @org.springframework.beans.factory.annotation.Autowired
    org.springframework.jdbc.core.JdbcTemplate jdbc;

    private static final byte[] CONTENT = "secret report".getBytes(StandardCharsets.UTF_8);

    private Long upload(User user, String filename) throws Exception {
        String body = mvc.perform(multipart("/api/files")
                        .file(new MockMultipartFile("file", filename, "text/plain", CONTENT))
                        .header(AUTHORIZATION, bearer(user)))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        return ((Number) JsonPath.read(body, "$.data.id")).longValue();
    }

    @Test
    void uploaderCanDownloadOwnFile() throws Exception {
        User owner = createUser(UserRole.USER);
        Long id = upload(owner, "report.txt");

        mvc.perform(get("/api/files/{id}", id).header(AUTHORIZATION, bearer(owner)))
                .andExpect(status().isOk())
                .andExpect(content().bytes(CONTENT));
    }

    @Test
    void otherUserCannotDownload_andCannotTellTheFileExists() throws Exception {
        User owner = createUser(UserRole.USER);
        User other = createUser(UserRole.USER);
        Long id = upload(owner, "report.txt");

        mvc.perform(get("/api/files/{id}", id).header(AUTHORIZATION, bearer(other)))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.error.code").value("C404"));
    }

    @Test
    void adminCanDownloadAnyFile() throws Exception {
        User owner = createUser(UserRole.USER);
        User admin = createUser(UserRole.ADMIN);
        Long id = upload(owner, "report.txt");

        mvc.perform(get("/api/files/{id}", id).header(AUTHORIZATION, bearer(admin)))
                .andExpect(status().isOk());
    }

    @Test
    void anonymousCannotDownload() throws Exception {
        User owner = createUser(UserRole.USER);
        Long id = upload(owner, "report.txt");

        mvc.perform(get("/api/files/{id}", id))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void accessPolicyBeanCanGrantAccessForBusinessRules() throws Exception {
        User owner = createUser(UserRole.USER);
        User other = createUser(UserRole.USER);
        Long publicId = upload(owner, "public-guide.txt");
        Long privateId = upload(owner, "salary.txt");

        mvc.perform(get("/api/files/{id}", publicId).header(AUTHORIZATION, bearer(other)))
                .andExpect(status().isOk());
        mvc.perform(get("/api/files/{id}", privateId).header(AUTHORIZATION, bearer(other)))
                .andExpect(status().isNotFound());
    }

    @Test
    void malformedContentTypeFromClient_isStoredAsOctetStream_andStillDownloads() throws Exception {
        User owner = createUser(UserRole.USER);
        String body = mvc.perform(multipart("/api/files")
                        .file(new MockMultipartFile("file", "weird.txt", "not a media type", CONTENT))
                        .header(AUTHORIZATION, bearer(owner)))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        Long id = ((Number) JsonPath.read(body, "$.data.id")).longValue();

        mvc.perform(get("/api/files/{id}", id).header(AUTHORIZATION, bearer(owner)))
                .andExpect(status().isOk())
                .andExpect(header().string("Content-Type", "application/octet-stream"))
                .andExpect(content().bytes(CONTENT));
    }

    @Test
    void spoofedHtmlContentType_stillDownloadsAsOctetStream() throws Exception {
        User owner = createUser(UserRole.USER);
        String body = mvc.perform(multipart("/api/files")
                        .file(new MockMultipartFile("file", "note.txt", "text/html", CONTENT))
                        .header(AUTHORIZATION, bearer(owner)))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        Long id = ((Number) JsonPath.read(body, "$.data.id")).longValue();

        mvc.perform(get("/api/files/{id}", id).header(AUTHORIZATION, bearer(owner)))
                .andExpect(status().isOk())
                .andExpect(header().string("Content-Type", "application/octet-stream"))
                .andExpect(header().string("X-Content-Type-Options", "nosniff"));
    }

    /** 파일 이름의 제어문자(NUL·개행)는 저장·로그·다운로드 헤더에 들어가지 않게 지운다 */
    @Test
    void controlCharactersAreStrippedFromUploadedNames() throws Exception {
        User user = createUser(UserRole.USER);
        Long id = upload(user, "re\u0000port\r\n.txt");

        String stored = jdbc.queryForObject("SELECT original_name FROM attachment WHERE id = ?", String.class, id);
        assertThat(stored).isEqualTo("report.txt");
    }
}
