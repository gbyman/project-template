package com.project.template.auth;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.http.HttpHeaders.AUTHORIZATION;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.project.template.ApiIntegrationTestBase;
import com.jayway.jsonpath.JsonPath;
import com.project.template.user.PasswordPolicy;
import com.project.template.user.User;
import com.project.template.user.UserRole;
import jakarta.servlet.http.Cookie;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.ResultActions;

/**
 * 비밀번호 변경 강제(access token claim pwc) + 본인 비밀번호 변경 API.
 * pwc 토큰은 me / password / logout / refresh (+ 공개 API) 만 허용, 그 외 403 A103.
 */
@ExtendWith(OutputCaptureExtension.class)
class PasswordChangeIntegrationTest extends ApiIntegrationTestBase {

    @Autowired
    JdbcTemplate jdbcTemplate;

    private static final String NEW_PASSWORD = "NewPass1234!";

    private User forcedUser(UserRole role) {
        User user = createUser(role);
        user.requirePasswordChange();
        return userRepository.save(user);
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
    void wrongCurrentPasswordIs400A104AndCountsAsFailure() throws Exception {
        User user = createUser(UserRole.USER);

        changePassword(bearer(user), "wrong-password", NEW_PASSWORD)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error.code").value("A104"))
                .andExpect(jsonPath("$.error.fieldErrors[0].field").value("currentPassword"));

        assertThat(userRepository.findById(user.getId()).orElseThrow().getFailedLoginCount()).isEqualTo(1);
    }

    /** 변경에 성공하면 그 전의 실패 횟수는 지운다 - 남아 있으면 나중에 로그인 한 번 틀려도 잠긴다 */
    @Test
    void successfulChangeClearsEarlierFailures() throws Exception {
        User user = createUser(UserRole.USER);
        String token = bearer(user);
        for (int i = 0; i < 4; i++) {
            changePassword(token, "wrong-password", NEW_PASSWORD).andExpect(status().isBadRequest());
        }

        changePassword(token, DEFAULT_PASSWORD, NEW_PASSWORD).andExpect(status().isOk());
        assertThat(userRepository.findById(user.getId()).orElseThrow().getFailedLoginCount()).isZero();
    }

    /** 세션을 가진 공격자가 현재 비밀번호를 무한히 추측하지 못하게 로그인과 같은 잠금을 쓴다 */
    @Test
    void wrongCurrentPasswordCountsTowardLoginLock() throws Exception {
        User user = createUser(UserRole.USER);
        String token = bearer(user);
        for (int i = 0; i < 5; i++) {
            changePassword(token, "wrong-password", NEW_PASSWORD).andExpect(status().isBadRequest());
        }

        changePassword(token, DEFAULT_PASSWORD, NEW_PASSWORD)
                .andExpect(status().isTooManyRequests())
                .andExpect(jsonPath("$.error.code").value("A102"));
        // 로그인 화면은 잠김을 따로 알리지 않는다 (계정 존재 여부 노출 방지) - 같은 A003
        login(user.getLoginId(), DEFAULT_PASSWORD).andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.error.code").value("A003"));
    }

    /** 사용 중지된 사용자가 남은 access token 으로 비밀번호를 바꿔 새 토큰을 계속 받는 것을 막는다 */
    @Test
    void disabledUserCannotChangePasswordToRenewTokens() throws Exception {
        User user = createUser(UserRole.USER);
        String token = bearer(user);
        jdbcTemplate.update("UPDATE users SET enabled = false WHERE id = ?", user.getId());

        // 사용 중지된 계정의 토큰은 인증(세션 검사)에서 거부된다 - 서비스의 DISABLED_USER 검사보다 앞
        changePassword(token, DEFAULT_PASSWORD, NEW_PASSWORD)
                .andExpect(status().isUnauthorized())
                .andExpect(header().doesNotExist(HttpHeaders.SET_COOKIE));
        assertThat(passwordEncoder.matches(DEFAULT_PASSWORD,
                userRepository.findById(user.getId()).orElseThrow().getPassword())).isTrue();
    }

    /** 규칙 위반 비밀번호(실제 비밀번호와 비슷한 경우가 많다)를 로그·응답에 남기지 않는다 */
    @Test
    void rejectedPasswordIsNotLoggedOrEchoed(CapturedOutput output) throws Exception {
        User user = createUser(UserRole.USER);
        String rejected = "Leak" + UUID.randomUUID().toString().substring(0, 4);   // 8자 → 규칙 위반

        String body = changePassword(bearer(user), DEFAULT_PASSWORD, rejected)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error.fieldErrors[0].field").value("newPassword"))
                .andReturn().getResponse().getContentAsString();

        assertThat(body).doesNotContain(rejected);
        assertThat(output.getAll()).doesNotContain(rejected);
    }

    @Test
    void newPasswordSameAsCurrentIs400() throws Exception {
        String current = "Current1234!";
        User user = createUser(uniqueId("same-"), UserRole.USER, current);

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
    void existingPasswordStillAuthenticatesButNewPasswordUsesTheUpdatedPolicy() throws Exception {
        String legacyPassword = "abcdefghij\u00a0";
        User user = createUser(uniqueId("legacy-"), UserRole.USER, legacyPassword);
        login(user, legacyPassword).andExpect(status().isOk());

        changePassword(bearer(user), legacyPassword, "klmnopqrst\u00a0")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error.fieldErrors[0].field").value("newPassword"))
                .andExpect(jsonPath("$.error.fieldErrors[0].reason").value(PasswordPolicy.RULE_MESSAGE));
        changePassword(bearer(user), legacyPassword, NEW_PASSWORD).andExpect(status().isOk());
    }

    @Test
    void newPasswordEqualToLoginIdIs400() throws Exception {
        String loginId = "login1" + UUID.randomUUID().toString().substring(0, 8);
        User user = createUser(loginId, UserRole.USER, "Current1234!");

        changePassword(bearer(user), "Current1234!", loginId)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error.code").value("C001"))
                .andExpect(jsonPath("$.error.fieldErrors[0].field").value("newPassword"))
                .andExpect(jsonPath("$.error.fieldErrors[0].reason").value(PasswordPolicy.SAME_AS_LOGIN_ID_MESSAGE));
    }
}
