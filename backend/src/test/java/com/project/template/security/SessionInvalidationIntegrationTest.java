package com.project.template.security;

import static org.springframework.http.HttpHeaders.AUTHORIZATION;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.nio.charset.StandardCharsets;

import com.jayway.jsonpath.JsonPath;
import com.project.template.ApiIntegrationTestBase;
import com.project.template.user.User;
import com.project.template.user.UserRole;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.web.servlet.ResultActions;

/**
 * 계정 상태가 바뀌면(비밀번호 초기화·사용 중지·역할 변경·본인 비밀번호 변경) 그 전에 발급된 access token 은
 * 만료(최대 30분)를 기다리지 않고 바로 거부된다 - 토큰의 세션 버전(sv)과 DB 값을 비교한다.
 */
class SessionInvalidationIntegrationTest extends ApiIntegrationTestBase {

    private ResultActions me(String token) throws Exception {
        return mvc.perform(get("/api/auth/me").header(AUTHORIZATION, token));
    }

    private ResultActions adminPost(User admin, String path, String json) throws Exception {
        return mvc.perform(post("/api/admin/users" + path).header(AUTHORIZATION, bearer(admin))
                .contentType(MediaType.APPLICATION_JSON).content(json));
    }

    @Test
    void adminPasswordResetEndsTheUsersExistingAccessTokens() throws Exception {
        User admin = createUser(UserRole.ADMIN);
        User user = createUser(UserRole.USER);
        String old = bearer(user);
        me(old).andExpect(status().isOk());

        adminPost(admin, "/" + user.getLoginId() + "/reset-password", "{\"password\":\"Reset-1234!x\"}")
                .andExpect(status().isOk());

        me(old).andExpect(status().isUnauthorized());
    }

    @Test
    void disablingAUserEndsTheirAccessTokens() throws Exception {
        User admin = createUser(UserRole.ADMIN);
        User user = createUser(UserRole.USER);
        String old = bearer(user);

        adminPost(admin, "/" + user.getLoginId() + "/disable", "").andExpect(status().isOk());

        me(old).andExpect(status().isUnauthorized());
    }

    @Test
    void demotedAdminCannotReadAnotherUsersAttachmentWithTheOldToken() throws Exception {
        User owner = createUser(UserRole.USER);
        String upload = mvc.perform(multipart("/api/files")
                        .file(new MockMultipartFile("file", "a.txt", "text/plain", "x".getBytes(StandardCharsets.UTF_8)))
                        .header(AUTHORIZATION, bearer(owner)))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        Number fileId = JsonPath.read(upload, "$.data.id");
        User admin = createUser(UserRole.ADMIN);
        String adminToken = bearer(admin);
        mvc.perform(get("/api/files/" + fileId).header(AUTHORIZATION, adminToken)).andExpect(status().isOk());

        User otherAdmin = createUser(UserRole.ADMIN);
        mvc.perform(patch("/api/admin/users/" + admin.getLoginId() + "/role").header(AUTHORIZATION, bearer(otherAdmin))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"role\":\"USER\"}"))
                .andExpect(status().isOk());

        mvc.perform(get("/api/files/" + fileId).header(AUTHORIZATION, adminToken)).andExpect(status().isUnauthorized());
    }

    @Test
    void ownPasswordChangeEndsOtherAccessTokensButNotTheNewOne() throws Exception {
        User user = createUser(UserRole.USER);
        String otherDevice = bearer(user);
        String newToken = "Bearer " + JsonPath.read(mvc.perform(post("/api/auth/password").header(AUTHORIZATION, bearer(user))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"currentPassword\":\"%s\",\"newPassword\":\"Changed-1234!x\"}".formatted(DEFAULT_PASSWORD)))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString(), "$.data.accessToken");

        me(otherDevice).andExpect(status().isUnauthorized());
        me(newToken).andExpect(status().isOk());
    }
}
