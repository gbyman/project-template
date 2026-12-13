package com.project.template.security;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.http.HttpHeaders.AUTHORIZATION;
import static org.springframework.http.HttpHeaders.SET_COOKIE;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Base64;
import java.util.List;
import java.util.UUID;

import javax.crypto.SecretKey;
import javax.crypto.spec.SecretKeySpec;

import com.jayway.jsonpath.JsonPath;
import com.project.template.ApiIntegrationTestBase;
import com.project.template.common.crypto.HashUtils;
import com.project.template.user.User;
import com.project.template.user.UserRole;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.JwsHeader;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;
import org.springframework.security.oauth2.jwt.NimbusJwtEncoder;
import org.springframework.test.web.servlet.MvcResult;

/**
 * 인증/인가가 백엔드에서 강제되는지 검증한다 (프론트 라우팅 가드와 무관하게).
 * SecurityConfig · @PreAuthorize · JWT 검증 · refresh token 회전 설정이 바뀌면 여기서 실패해야 한다.
 */
class SecurityIntegrationTest extends ApiIntegrationTestBase {

    @Autowired
    SecretKey jwtSecretKey;

    @Autowired
    JdbcTemplate jdbcTemplate;

    /** 테스트용 JWT 직접 생성 (서명 키 / 만료 / issuer 를 조작) */
    private String token(SecretKey key, User user, String issuer, Instant issuedAt, Instant expiresAt) {
        JwtClaimsSet claims = JwtClaimsSet.builder()
                .issuer(issuer)
                .issuedAt(issuedAt)
                .expiresAt(expiresAt)
                .subject(user.getLoginId())
                .claim(JwtTokenProvider.CLAIM_USER_ID, user.getId())
                .claim(JwtTokenProvider.CLAIM_ROLES, List.of(user.getRole().name()))
                .build();
        String jwt = NimbusJwtEncoder.withSecretKey(key).algorithm(MacAlgorithm.HS256).build()
                .encode(JwtEncoderParameters.from(JwsHeader.with(MacAlgorithm.HS256).build(), claims))
                .getTokenValue();
        return "Bearer " + jwt;
    }

    private static SecretKey randomKey() {
        return new SecretKeySpec(UUID.randomUUID().toString().repeat(2).getBytes(StandardCharsets.UTF_8), "HmacSHA256");
    }

    @Nested
    class Authentication {

        @Test
        void apiWithoutToken_is401() throws Exception {
            mvc.perform(get("/api/test/items"))
                    .andExpect(status().isUnauthorized())
                    .andExpect(jsonPath("$.error.code").value("A001"));
        }

        @Test
        void validToken_isAccepted() throws Exception {
            mvc.perform(get("/api/test/items").header(AUTHORIZATION, bearer(createUser(UserRole.USER))))
                    .andExpect(status().isOk());
        }

        @Test
        void tokenSignedWithAnotherKey_is401() throws Exception {
            User user = createUser(UserRole.ADMIN);
            Instant now = Instant.now();
            mvc.perform(get("/api/test/items")
                            .header(AUTHORIZATION, token(randomKey(), user, "project-template", now, now.plusSeconds(600))))
                    .andExpect(status().isUnauthorized());
        }

        @Test
        void expiredToken_is401WithExpiredCode() throws Exception {
            User user = createUser(UserRole.USER);
            Instant past = Instant.now().minusSeconds(3600);
            mvc.perform(get("/api/test/items")
                            .header(AUTHORIZATION, token(jwtSecretKey, user, "project-template", past, past.plusSeconds(600))))
                    .andExpect(status().isUnauthorized())
                    .andExpect(jsonPath("$.error.code").value("A002"));
        }

        @Test
        void tokenFromAnotherIssuer_is401() throws Exception {
            User user = createUser(UserRole.USER);
            Instant now = Instant.now();
            mvc.perform(get("/api/test/items")
                            .header(AUTHORIZATION, token(jwtSecretKey, user, "other-system", now, now.plusSeconds(600))))
                    .andExpect(status().isUnauthorized());
        }

        @Test
        void unsignedAlgNoneToken_is401() throws Exception {
            Base64.Encoder b64 = Base64.getUrlEncoder().withoutPadding();
            String header = b64.encodeToString("{\"alg\":\"none\"}".getBytes(StandardCharsets.UTF_8));
            String payload = b64.encodeToString(("{\"sub\":\"admin\",\"iss\":\"project-template\",\"roles\":[\"ADMIN\"],\"exp\":"
                    + Instant.now().plusSeconds(600).getEpochSecond() + "}").getBytes(StandardCharsets.UTF_8));
            mvc.perform(get("/api/test/items").header(AUTHORIZATION, "Bearer " + header + "." + payload + "."))
                    .andExpect(status().isUnauthorized());
        }

        @Test
        void healthCheckIsPublic() throws Exception {
            mvc.perform(get("/actuator/health")).andExpect(status().isOk());
        }
    }

    @Nested
    class Authorization {

        @Test
        void userCannotCallAdminApi() throws Exception {
            mvc.perform(post("/api/admin/batch/test-echo").header(AUTHORIZATION, bearer(createUser(UserRole.USER))))
                    .andExpect(status().isForbidden())
                    .andExpect(jsonPath("$.error.code").value("A100"));
        }

        @Test
        void userCannotCallAdminOnlyMethod_methodSecurity() throws Exception {
            mvc.perform(delete("/api/test/items/{id}", 1).header(AUTHORIZATION, bearer(createUser(UserRole.USER))))
                    .andExpect(status().isForbidden());
            mvc.perform(delete("/api/test/items/{id}", 1).header(AUTHORIZATION, bearer(createUser(UserRole.ADMIN))))
                    .andExpect(status().isOk());
        }

        @Test
        void actuatorIsAdminOnly() throws Exception {
            mvc.perform(get("/actuator/metrics").header(AUTHORIZATION, bearer(createUser(UserRole.USER))))
                    .andExpect(status().isForbidden());
            mvc.perform(get("/actuator/metrics").header(AUTHORIZATION, bearer(createUser(UserRole.ADMIN))))
                    .andExpect(status().isOk());
        }
    }

    @Nested
    class RefreshToken {

        @Test
        void loginIssuesHttpOnlyStrictCookie_andNoRefreshTokenInBody() throws Exception {
            User user = createUser(UserRole.USER);
            MvcResult result = login(user.getLoginId(), DEFAULT_PASSWORD).andReturn();

            assertThat(result.getResponse().getStatus()).isEqualTo(200);
            String setCookie = result.getResponse().getHeader(SET_COOKIE);
            assertThat(setCookie).contains("refresh_token=", "HttpOnly", "SameSite=Strict", "Path=/api/auth");
            assertThat(result.getResponse().getContentAsString()).doesNotContain("refreshToken");
        }

        @Test
        void wrongPasswordAndUnknownUser_lookIdentical() throws Exception {
            User user = createUser(UserRole.USER);
            String wrongPassword = login(user.getLoginId(), "wrong-password")
                    .andExpect(status().isUnauthorized())
                    .andReturn().getResponse().getContentAsString();
            String unknownUser = login("no-such-user-" + UUID.randomUUID(), "wrong-password")
                    .andExpect(status().isUnauthorized())
                    .andReturn().getResponse().getContentAsString();

            Object wrongError = JsonPath.read(wrongPassword, "$.error");
            Object unknownError = JsonPath.read(unknownUser, "$.error");
            assertThat(wrongError).isEqualTo(unknownError);
            assertThat((String) JsonPath.read(wrongPassword, "$.error.code")).isEqualTo("A003");
        }

        @Test
        void refreshTokenRotates_andOldTokenCannotBeReused() throws Exception {
            User user = createUser(UserRole.USER);
            Cookie first = refreshCookie(login(user.getLoginId(), DEFAULT_PASSWORD).andReturn());

            MvcResult rotated = mvc.perform(post("/api/auth/refresh").cookie(first))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.data.accessToken").isNotEmpty())
                    .andReturn();
            assertThat(refreshCookie(rotated).getValue()).isNotEqualTo(first.getValue());

            // grace(app.jwt.refresh-reuse-grace)가 지난 이전 토큰 재사용 → 거부 (rotated_at 기반 재사용 감지 경로)
            int updated = jdbcTemplate.update(
                    "UPDATE refresh_token SET rotated_at = rotated_at - interval '1 hour' "
                            + "WHERE token_hash = ? AND rotated_at IS NOT NULL",
                    HashUtils.sha256Hex(first.getValue()));
            assertThat(updated).isEqualTo(1);
            mvc.perform(post("/api/auth/refresh").cookie(first))
                    .andExpect(status().isUnauthorized())
                    .andExpect(jsonPath("$.error.code").value("A004"));
        }

        @Test
        void reusingARotatedTokenAfterGraceRevokesTheWholeChain() throws Exception {
            // 쿠키를 훔친 사람이 먼저 갱신하면 원래 사용자의 다음 갱신이 "회전된 토큰 재사용"이 된다 →
            // 그 사용자의 refresh token 을 모두 폐기해 훔친 쪽 사슬도 끊는다
            User user = createUser(UserRole.USER);
            Cookie first = refreshCookie(login(user.getLoginId(), DEFAULT_PASSWORD).andReturn());
            Cookie second = refreshCookie(mvc.perform(post("/api/auth/refresh").cookie(first))
                    .andExpect(status().isOk()).andReturn());

            jdbcTemplate.update("UPDATE refresh_token SET rotated_at = rotated_at - interval '1 hour' WHERE token_hash = ?",
                    HashUtils.sha256Hex(first.getValue()));
            mvc.perform(post("/api/auth/refresh").cookie(first)).andExpect(status().isUnauthorized());

            mvc.perform(post("/api/auth/refresh").cookie(second)).andExpect(status().isUnauthorized());
        }

        @Test
        void concurrentRefreshWithSameCookie_bothSucceedWithinGrace() throws Exception {
            User user = createUser(UserRole.USER);
            Cookie cookie = refreshCookie(login(user.getLoginId(), DEFAULT_PASSWORD).andReturn());

            // 여러 탭이 같은 cookie 로 거의 동시에 refresh (브라우저 복원 등)
            mvc.perform(post("/api/auth/refresh").cookie(cookie)).andExpect(status().isOk());
            mvc.perform(post("/api/auth/refresh").cookie(cookie)).andExpect(status().isOk());
        }

        @Test
        void logoutWithExpiredAccessToken_stillRevokesRefreshToken() throws Exception {
            User user = createUser(UserRole.USER);
            Cookie cookie = refreshCookie(login(user.getLoginId(), DEFAULT_PASSWORD).andReturn());
            Instant past = Instant.now().minusSeconds(3600);

            mvc.perform(post("/api/auth/logout").cookie(cookie)
                            .header(AUTHORIZATION, token(jwtSecretKey, user, "project-template", past, past.plusSeconds(600))))
                    .andExpect(status().isOk());
            mvc.perform(post("/api/auth/refresh").cookie(cookie)).andExpect(status().isUnauthorized());
        }

        @Test
        void logoutRevokesRefreshToken() throws Exception {
            User user = createUser(UserRole.USER);
            Cookie cookie = refreshCookie(login(user.getLoginId(), DEFAULT_PASSWORD).andReturn());

            mvc.perform(post("/api/auth/logout").cookie(cookie)).andExpect(status().isOk());
            mvc.perform(post("/api/auth/refresh").cookie(cookie)).andExpect(status().isUnauthorized());
        }

        @Test
        void disabledUserCannotRefresh() throws Exception {
            User user = createUser(UserRole.USER);
            Cookie cookie = refreshCookie(login(user.getLoginId(), DEFAULT_PASSWORD).andReturn());

            user.disable();
            userRepository.save(user);

            mvc.perform(post("/api/auth/refresh").cookie(cookie)).andExpect(status().isUnauthorized());
        }
    }
}
