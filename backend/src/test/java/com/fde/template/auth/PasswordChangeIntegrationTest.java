package com.fde.template.auth;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.http.HttpHeaders.AUTHORIZATION;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fde.template.ApiIntegrationTestBase;
import com.jayway.jsonpath.JsonPath;
import com.fde.template.user.PasswordPolicy;
import com.fde.template.user.User;
import com.fde.template.user.UserRole;
import jakarta.servlet.http.Cookie;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.ResultActions;

/**
 * 비밀번호 변경 강제(access token claim pwc) + 본인 비밀번호 변경 API.
 * pwc 토큰은 me / password / logout / refresh (+ 공개 API) 만 허용, 그 외 403 A103.
 */
class PasswordChangeIntegrationTest extends ApiIntegrationTestBase {

    private static final String NEW_PASSWORD = "NewPass1234!";

    private User forcedUser(UserRole role) {
        User user = createUser(role);
        user.requirePasswordChange();
        return userRepository.save(user);
    }

    private User userWithPassword(String loginId, String rawPassword) {
        return userRepository.save(new User(loginId, passwordEncoder.encode(rawPassword), "테스트", null, null,
                UserRole.USER));
    }

    private ResultActions login(String loginId, String password) throws Exception {
        return mvc.perform(post("/api/auth/login")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"loginId\":\"%s\",\"password\":\"%s\"}".formatted(loginId, password)));
    }

    private static Cookie refreshCookie(MvcResult result) {
        return new Cookie("refresh_token", result.getResponse().getCookie("refresh_token").getValue());
    }

    private static String accessToken(MvcResult result) throws Exception {
        return JsonPath.read(result.getResponse().getContentAsString(), "$.data.accessToken");
    }

    private ResultActions changePassword(String bearer, String current, String next) throws Exception {
        return mvc.perform(post("/api/auth/password")
                .header(AUTHORIZATION, bearer)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"currentPassword\":\"%s\",\"newPassword\":\"%s\"}".formatted(current, next)));
    }

    @Test
    void pwcTokenIsRejectedOnBusinessApi() throws Exception {
        User user = forcedUser(UserRole.USER);
        mvc.perform(get("/api/test/items").header(AUTHORIZATION, bearer(user)))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.error.code").value("A103"));
    }

    @Test
    void pwcTokenIsRejectedOnAdminApi() throws Exception {
        User admin = forcedUser(UserRole.ADMIN);
        mvc.perform(post("/api/admin/users/{loginId}/unlock", admin.getLoginId()).header(AUTHORIZATION, bearer(admin)))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.error.code").value("A103"));
    }

    @Test
    void pwcTokenCanReadMe() throws Exception {
        User user = forcedUser(UserRole.USER);
        mvc.perform(get("/api/auth/me").header(AUTHORIZATION, bearer(user)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.passwordChangeRequired").value(true));
    }

    @Test
    void loginResponseCarriesFlag() throws Exception {
        User forced = forcedUser(UserRole.USER);
        login(forced.getLoginId(), DEFAULT_PASSWORD)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.user.passwordChangeRequired").value(true));

        User normal = createUser(UserRole.USER);
        login(normal.getLoginId(), DEFAULT_PASSWORD)
                .andExpect(jsonPath("$.data.user.passwordChangeRequired").value(false));
    }

    @Test
    void refreshKeepsPwcClaimUntilChanged() throws Exception {
        User user = forcedUser(UserRole.USER);
        MvcResult loggedIn = login(user.getLoginId(), DEFAULT_PASSWORD).andReturn();

        MvcResult refreshed = mvc.perform(post("/api/auth/refresh").cookie(refreshCookie(loggedIn)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.user.passwordChangeRequired").value(true))
                .andReturn();

        mvc.perform(get("/api/test/items").header(AUTHORIZATION, "Bearer " + accessToken(refreshed)))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.error.code").value("A103"));
    }

    @Test
    void changePasswordClearsFlagAndIssuesWorkingToken() throws Exception {
        User user = forcedUser(UserRole.USER);

        MvcResult changed = changePassword(bearer(user), DEFAULT_PASSWORD, NEW_PASSWORD)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.user.passwordChangeRequired").value(false))
                .andReturn();
        assertThat(changed.getResponse().getHeader(HttpHeaders.SET_COOKIE)).contains("refresh_token=", "HttpOnly");

        mvc.perform(get("/api/test/items").header(AUTHORIZATION, "Bearer " + accessToken(changed)))
                .andExpect(status().isOk());
        login(user.getLoginId(), NEW_PASSWORD).andExpect(status().isOk());
        login(user.getLoginId(), DEFAULT_PASSWORD).andExpect(status().isUnauthorized());
    }

    @Test
    void changePasswordRevokesOtherRefreshTokens() throws Exception {
        User user = createUser(UserRole.USER);
        Cookie first = refreshCookie(login(user.getLoginId(), DEFAULT_PASSWORD).andReturn());
        login(user.getLoginId(), DEFAULT_PASSWORD).andReturn();

        changePassword(bearer(user), DEFAULT_PASSWORD, NEW_PASSWORD).andExpect(status().isOk());

        mvc.perform(post("/api/auth/refresh").cookie(first))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.error.code").value("A004"));
    }

    @Test
    void wrongCurrentPasswordIs400A104() throws Exception {
        User user = createUser(UserRole.USER);

        changePassword(bearer(user), "wrong-password", NEW_PASSWORD)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error.code").value("A104"))
                .andExpect(jsonPath("$.error.fieldErrors[0].field").value("currentPassword"));

        assertThat(userRepository.findById(user.getId()).orElseThrow().getFailedLoginCount()).isZero();
    }

    @Test
    void newPasswordSameAsCurrentIs400() throws Exception {
        String current = "Current1234!";
        User user = userWithPassword("same-" + UUID.randomUUID().toString().substring(0, 8), current);

        changePassword(bearer(user), current, current)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error.code").value("C001"))
                .andExpect(jsonPath("$.error.fieldErrors[0].field").value("newPassword"))
                .andExpect(jsonPath("$.error.fieldErrors[0].reason").value(PasswordPolicy.SAME_AS_CURRENT_MESSAGE));
    }

    @Test
    void newPasswordRuleViolationIs400() throws Exception {
        User user = createUser(UserRole.USER);

        changePassword(bearer(user), DEFAULT_PASSWORD, "short1!")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error.code").value("C001"))
                .andExpect(jsonPath("$.error.fieldErrors[0].field").value("newPassword"));
    }

    @Test
    void newPasswordEqualToLoginIdIs400() throws Exception {
        String loginId = "login1" + UUID.randomUUID().toString().substring(0, 8);
        User user = userWithPassword(loginId, "Current1234!");

        changePassword(bearer(user), "Current1234!", loginId)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error.code").value("C001"))
                .andExpect(jsonPath("$.error.fieldErrors[0].field").value("newPassword"))
                .andExpect(jsonPath("$.error.fieldErrors[0].reason").value(PasswordPolicy.SAME_AS_LOGIN_ID_MESSAGE));
    }
}
