package com.project.template.user;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.http.HttpHeaders.AUTHORIZATION;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.project.template.ApiIntegrationTestBase;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.ResultActions;

/**
 * 관리자 권한 변경 (PATCH /api/admin/users/{loginId}/role).
 * 자기 강등 409 U003, 강등된 관리자의 남은 토큰으로는 변경 불가(403), 변경 시 대상의 로그인 세션(refresh token) 폐기.
 */
class UserRoleChangeIntegrationTest extends ApiIntegrationTestBase {

    private ResultActions changeRole(User actor, String loginId, String body) throws Exception {
        return mvc.perform(patch("/api/admin/users/{loginId}/role", loginId)
                .header(AUTHORIZATION, bearer(actor))
                .contentType(MediaType.APPLICATION_JSON)
                .content(body));
    }

    private ResultActions changeRole(User actor, User target, UserRole role) throws Exception {
        return changeRole(actor, target.getLoginId(), "{\"role\":\"" + role.name() + "\"}");
    }

    private UserRole roleOf(User user) {
        return userRepository.findById(user.getId()).orElseThrow().getRole();
    }

    private Cookie loginRefreshCookie(User user) throws Exception {
        var result = mvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"loginId\":\"%s\",\"password\":\"%s\"}".formatted(user.getLoginId(), DEFAULT_PASSWORD)))
                .andExpect(status().isOk())
                .andReturn();
        return new Cookie("refresh_token", result.getResponse().getCookie("refresh_token").getValue());
    }

    @Test
    void promotesUserToAdmin() throws Exception {
        User admin = createUser(UserRole.ADMIN);
        User target = createUser(UserRole.USER);
        changeRole(admin, target, UserRole.ADMIN).andExpect(status().isOk());
        assertThat(roleOf(target)).isEqualTo(UserRole.ADMIN);
    }

    @Test
    void demotesOtherAdmin() throws Exception {
        User admin = createUser(UserRole.ADMIN);
        User target = createUser(UserRole.ADMIN);
        changeRole(admin, target, UserRole.USER).andExpect(status().isOk());
        assertThat(roleOf(target)).isEqualTo(UserRole.USER);
    }

    @Test
    void cannotDemoteSelf() throws Exception {
        User admin = createUser(UserRole.ADMIN);
        changeRole(admin, admin, UserRole.USER)
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.error.code").value("U003"));
        assertThat(roleOf(admin)).isEqualTo(UserRole.ADMIN);
    }

    @Test
    void demotedAdminCannotDemoteOthers() throws Exception {
        User a = createUser(UserRole.ADMIN);
        User b = createUser(UserRole.ADMIN);
        String bToken = bearer(b);
        changeRole(a, b, UserRole.USER).andExpect(status().isOk());

        mvc.perform(patch("/api/admin/users/{loginId}/role", a.getLoginId())
                        .header(AUTHORIZATION, bToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"role\":\"USER\"}"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.error.code").value("A100"));
        assertThat(roleOf(a)).isEqualTo(UserRole.ADMIN);
    }

    @Test
    void demotedAdminCannotPromoteOthers() throws Exception {
        User a = createUser(UserRole.ADMIN);
        User b = createUser(UserRole.ADMIN);
        User target = createUser(UserRole.USER);
        String bToken = bearer(b);
        changeRole(a, b, UserRole.USER).andExpect(status().isOk());

        mvc.perform(patch("/api/admin/users/{loginId}/role", target.getLoginId())
                        .header(AUTHORIZATION, bToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"role\":\"ADMIN\"}"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.error.code").value("A100"));
        assertThat(roleOf(target)).isEqualTo(UserRole.USER);
    }

    @Test
    void sameRoleIsNoOpAndKeepsSessions() throws Exception {
        User admin = createUser(UserRole.ADMIN);
        User target = createUser(UserRole.USER);
        Cookie cookie = loginRefreshCookie(target);
        changeRole(admin, target, UserRole.USER).andExpect(status().isOk());
        mvc.perform(post("/api/auth/refresh").cookie(cookie)).andExpect(status().isOk());
    }

    @Test
    void roleChangeRevokesRefreshTokens() throws Exception {
        User admin = createUser(UserRole.ADMIN);
        User target = createUser(UserRole.USER);
        Cookie cookie = loginRefreshCookie(target);
        changeRole(admin, target, UserRole.ADMIN).andExpect(status().isOk());
        mvc.perform(post("/api/auth/refresh").cookie(cookie)).andExpect(status().isUnauthorized());
    }

    @Test
    void userCannotChangeRole() throws Exception {
        User user = createUser(UserRole.USER);
        User target = createUser(UserRole.USER);
        changeRole(user, target, UserRole.ADMIN).andExpect(status().isForbidden());
        assertThat(roleOf(target)).isEqualTo(UserRole.USER);
    }

    @Test
    void unknownUserIs404() throws Exception {
        User admin = createUser(UserRole.ADMIN);
        changeRole(admin, "no-such-user-x", "{\"role\":\"ADMIN\"}")
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.error.code").value("C404"));
    }

    @Test
    void missingRoleIs400() throws Exception {
        User admin = createUser(UserRole.ADMIN);
        User target = createUser(UserRole.USER);
        changeRole(admin, target.getLoginId(), "{}")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error.code").value("C001"));
    }
}
