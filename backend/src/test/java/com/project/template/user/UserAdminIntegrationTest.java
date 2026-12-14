package com.project.template.user;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.http.HttpHeaders.AUTHORIZATION;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.LocalDateTime;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

import com.project.template.ApiIntegrationTestBase;
import com.project.template.common.util.DateTimeUtils;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * 관리자 사용자 관리 API (/api/admin/users, ADMIN 전용).
 * 목록·등록·비밀번호 초기화·사용 중지/재사용·잠금 해제. 변경 API 는 요청자가 DB 에서도 사용 가능한 ADMIN 이어야 한다.
 */
class UserAdminIntegrationTest extends ApiIntegrationTestBase {

    private static final int MAX_FAILURES = 5;

    @Autowired
    JdbcTemplate jdbcTemplate;

    @Autowired
    TransactionTemplate transactionTemplate;

    @Autowired
    PlatformTransactionManager transactionManager;

    private User userWithLoginId(String loginId, UserRole role) {
        return userRepository.save(new User(loginId, passwordEncoder.encode(DEFAULT_PASSWORD), "이름",
                null, role));
    }

    private void failTimes(User user, int times) throws Exception {
        for (int i = 0; i < times; i++) {
            login(user, "wrong-password");
        }
    }

    private ResultActions refresh(Cookie cookie) throws Exception {
        return mvc.perform(post("/api/auth/refresh").cookie(cookie));
    }

    private ResultActions create(String bearer, String loginId, String role, String password) throws Exception {
        return mvc.perform(post("/api/admin/users")
                .header(AUTHORIZATION, bearer)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"loginId\":\"%s\",\"name\":\"신규\",\"role\":\"%s\",\"password\":\"%s\"}"
                        .formatted(loginId, role, password)));
    }

    private ResultActions create(User caller, String loginId, String password) throws Exception {
        return create(bearer(caller), loginId, "USER", password);
    }

    private ResultActions action(User caller, String loginId, String action) throws Exception {
        return mvc.perform(post("/api/admin/users/{loginId}/" + action, loginId).header(AUTHORIZATION, bearer(caller)));
    }

    private ResultActions unlock(User caller, String loginId) throws Exception {
        return action(caller, loginId, "unlock");
    }

    private ResultActions resetPassword(User caller, String loginId, String password) throws Exception {
        return mvc.perform(post("/api/admin/users/{loginId}/reset-password", loginId)
                .header(AUTHORIZATION, bearer(caller))
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"password\":\"%s\"}".formatted(password)));
    }

    private void lockUntil(User user, LocalDateTime until) {
        jdbcTemplate.update("UPDATE users SET locked_until = ? WHERE id = ?", until, user.getId());
    }

    // ---------------- 잠금 해제 ----------------

    @Test
    void adminUnlocksLockedAccount() throws Exception {
        User locked = createUser(UserRole.USER);
        failTimes(locked, MAX_FAILURES);
        login(locked, DEFAULT_PASSWORD).andExpect(status().isUnauthorized());   // 잠김도 A003 (계정 존재 여부 비노출)

        unlock(createUser(UserRole.ADMIN), locked.getLoginId()).andExpect(status().isOk());

        login(locked, DEFAULT_PASSWORD).andExpect(status().isOk());
    }

    @Test
    void unlockAlsoResetsFailureCount() throws Exception {
        User user = createUser(UserRole.USER);
        failTimes(user, MAX_FAILURES - 1);

        unlock(createUser(UserRole.ADMIN), user.getLoginId()).andExpect(status().isOk());

        // 초기화되지 않았다면 다음 1회 실패로 바로 잠긴다
        failTimes(user, MAX_FAILURES - 1);
        login(user, DEFAULT_PASSWORD).andExpect(status().isOk());
    }

    @Test
    void userCannotUnlock() throws Exception {
        User locked = createUser(UserRole.USER);
        failTimes(locked, MAX_FAILURES);

        unlock(createUser(UserRole.USER), locked.getLoginId())
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.error.code").value("A100"));
        login(locked, DEFAULT_PASSWORD).andExpect(status().isUnauthorized());   // 잠김도 A003 (계정 존재 여부 비노출)
    }

    @Test
    void unknownLoginIdIs404() throws Exception {
        unlock(createUser(UserRole.ADMIN), "no-such-user")
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.error.code").value("C404"));
    }

    // ---------------- 권한 ----------------

    @Test
    void userCannotListOrCreate() throws Exception {
        User user = createUser(UserRole.USER);
        mvc.perform(get("/api/admin/users").header(AUTHORIZATION, bearer(user)))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.error.code").value("A100"));
        create(user, uniqueId("x"), "Welcome1234!")
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.error.code").value("A100"));
    }

    @Test
    void disabledAdminTokenCannotMutate() throws Exception {
        User admin = createUser(UserRole.ADMIN);
        String token = bearer(admin);
        jdbcTemplate.update("UPDATE users SET enabled = false WHERE id = ?", admin.getId());

        // 사용 중지된 계정의 토큰은 인증 단계(세션 검사)에서 거부된다
        create(token, uniqueId("evil"), "ADMIN", "Welcome1234!")
                .andExpect(status().isUnauthorized());
    }

    // ---------------- 목록 ----------------

    @Test
    void listSearchesByKeywordAndRole() throws Exception {
        String prefix = uniqueId("p");
        userWithLoginId(prefix + "-u1", UserRole.USER);
        userWithLoginId(prefix + "-u2", UserRole.USER);
        userWithLoginId(prefix + "-a1", UserRole.ADMIN);

        mvc.perform(get("/api/admin/users").param("keyword", prefix).param("role", "USER")
                        .header(AUTHORIZATION, bearer(createUser(UserRole.ADMIN))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.totalElements").value(2))
                .andExpect(jsonPath("$.data.content[0].id").isNumber())
                .andExpect(jsonPath("$.data.content[0].loginId").exists())
                .andExpect(jsonPath("$.data.content[0].name").value("이름"))
                .andExpect(jsonPath("$.data.content[0].role").value("USER"))
                .andExpect(jsonPath("$.data.content[0].enabled").value(true))
                .andExpect(jsonPath("$.data.content[0].locked").value(false))
                .andExpect(jsonPath("$.data.content[0].passwordChangeRequired").value(false))
                .andExpect(jsonPath("$.data.content[0].createdAt").exists());
    }

    @Test
    void lockedIsFalseAfterLockExpires() throws Exception {
        User expired = createUser(UserRole.USER);
        User active = createUser(UserRole.USER);
        LocalDateTime now = DateTimeUtils.now();
        lockUntil(expired, now.minusMinutes(1));
        lockUntil(active, now.plusMinutes(10));
        User admin = createUser(UserRole.ADMIN);

        mvc.perform(get("/api/admin/users").param("keyword", expired.getLoginId()).header(AUTHORIZATION, bearer(admin)))
                .andExpect(jsonPath("$.data.content[0].locked").value(false));
        mvc.perform(get("/api/admin/users").param("keyword", active.getLoginId()).header(AUTHORIZATION, bearer(admin)))
                .andExpect(jsonPath("$.data.content[0].locked").value(true));
    }

    // ---------------- 등록 ----------------

    @Test
    void createsUserWithForcedChange() throws Exception {
        String loginId = uniqueId("new");
        create(createUser(UserRole.ADMIN), loginId, "Welcome1234!")
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data").isNumber());

        login(loginId, "Welcome1234!")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.user.passwordChangeRequired").value(true));
    }

    @Test
    void duplicateLoginIdIs409U001() throws Exception {
        User existing = createUser(UserRole.USER);
        create(createUser(UserRole.ADMIN), existing.getLoginId(), "Welcome1234!")
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.error.code").value("U001"))
                .andExpect(jsonPath("$.error.fieldErrors[0].field").value("loginId"));
    }

    @Test
    void loginIdDifferingOnlyInCaseIsDuplicate() throws Exception {
        User existing = createUser(UserRole.USER);
        create(createUser(UserRole.ADMIN), existing.getLoginId().toUpperCase(), "Welcome1234!")
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.error.code").value("U001"));
    }

    @Test
    void weakPasswordIs400WithFieldError() throws Exception {
        create(createUser(UserRole.ADMIN), uniqueId("weak"), "abc")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error.code").value("C001"))
                .andExpect(jsonPath("$.error.fieldErrors[0].field").value("password"));
    }

    @Test
    void createAndResetRejectUnicodeWhitespaceAsTheOnlyOtherKind() throws Exception {
        User admin = createUser(UserRole.ADMIN);
        User target = createUser(UserRole.USER);
        String weak = "abcdefghij\u00a0";

        create(admin, uniqueId("weak"), weak)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error.fieldErrors[0].field").value("password"))
                .andExpect(jsonPath("$.error.fieldErrors[0].reason").value(PasswordPolicy.RULE_MESSAGE));
        resetPassword(admin, target.getLoginId(), weak)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error.fieldErrors[0].field").value("password"))
                .andExpect(jsonPath("$.error.fieldErrors[0].reason").value(PasswordPolicy.RULE_MESSAGE));
        login(target, DEFAULT_PASSWORD).andExpect(status().isOk());
    }

    @Test
    void passwordEqualToLoginIdIs400() throws Exception {
        create(createUser(UserRole.ADMIN), "newuser12345", "newuser12345")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error.code").value("C001"))
                .andExpect(jsonPath("$.error.fieldErrors[0].field").value("password"))
                .andExpect(jsonPath("$.error.fieldErrors[0].reason").value(PasswordPolicy.SAME_AS_LOGIN_ID_MESSAGE));
    }

    @Test
    void invalidLoginIdIs400() throws Exception {
        create(createUser(UserRole.ADMIN), "a b", "Welcome1234!")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error.code").value("C001"))
                .andExpect(jsonPath("$.error.fieldErrors[0].field").value("loginId"));
    }

    // ---------------- 비밀번호 초기화 ----------------

    @Test
    void resetPasswordForcesChangeUnlocksAndRevokesRefresh() throws Exception {
        User target = createUser(UserRole.USER);
        Cookie cookie = refreshCookie(login(target, DEFAULT_PASSWORD).andReturn());
        lockUntil(target, DateTimeUtils.now().plusMinutes(10));

        resetPassword(createUser(UserRole.ADMIN), target.getLoginId(), "Reset1234!").andExpect(status().isOk());

        refresh(cookie).andExpect(status().isUnauthorized()).andExpect(jsonPath("$.error.code").value("A004"));
        login(target, "Reset1234!")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.user.passwordChangeRequired").value(true));
    }

    @Test
    void resetUnknownLoginIdIs404() throws Exception {
        resetPassword(createUser(UserRole.ADMIN), "no-such-user", "Reset1234!")
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.error.code").value("C404"));
    }

    // ---------------- 사용 중지 / 재사용 ----------------

    @Test
    void disableRevokesRefreshAndBlocksLogin() throws Exception {
        User target = createUser(UserRole.USER);
        Cookie cookie = refreshCookie(login(target, DEFAULT_PASSWORD).andReturn());

        action(createUser(UserRole.ADMIN), target.getLoginId(), "disable").andExpect(status().isOk());

        refresh(cookie).andExpect(status().isUnauthorized());
        login(target, DEFAULT_PASSWORD)
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.error.code").value("A101"));
    }

    @Test
    void enableRestoresLogin() throws Exception {
        User target = createUser(UserRole.USER);
        User admin = createUser(UserRole.ADMIN);
        action(admin, target.getLoginId(), "disable").andExpect(status().isOk());

        action(admin, target.getLoginId(), "enable").andExpect(status().isOk());

        login(target, DEFAULT_PASSWORD).andExpect(status().isOk());
    }

    @Test
    void cannotDisableSelfIs409U002() throws Exception {
        User admin = createUser(UserRole.ADMIN);
        action(admin, admin.getLoginId(), "disable")
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.error.code").value("U002"));
    }

    /** 관리자 둘이 서로를 동시에 사용 중지해 아무도 남지 않는 경우를 막는 행 잠금 */
    @Test
    void disableWaitsForConcurrentAdminLock() throws Exception {
        User admin = createUser(UserRole.ADMIN);
        User target = createUser(UserRole.USER);
        CountDownLatch locked = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        Thread holder = new Thread(() -> transactionTemplate.executeWithoutResult(tx -> {
            userRepository.findEnabledAdminsForUpdate();
            locked.countDown();
            try {
                release.await(10, TimeUnit.SECONDS);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        }));
        holder.start();
        assertThat(locked.await(10, TimeUnit.SECONDS)).isTrue();

        CompletableFuture<Integer> request = CompletableFuture.supplyAsync(() -> {
            try {
                return action(admin, target.getLoginId(), "disable").andReturn().getResponse().getStatus();
            } catch (Exception e) {
                throw new IllegalStateException(e);
            }
        });
        try {
            assertThatThrownBy(() -> request.get(500, TimeUnit.MILLISECONDS)).isInstanceOf(TimeoutException.class);
        } finally {
            release.countDown();
            holder.join();
        }
        assertThat(request.get(10, TimeUnit.SECONDS)).isEqualTo(200);
    }

    @Test
    void keywordSearchTreatsUnderscoreLiterally() throws Exception {
        User admin = createUser(UserRole.ADMIN);
        String tag = uniqueId("lk");
        createUser(tag + "a_b", UserRole.USER, DEFAULT_PASSWORD);
        createUser(tag + "axb", UserRole.USER, DEFAULT_PASSWORD);

        mvc.perform(get("/api/admin/users").param("keyword", tag + "a_b").header(AUTHORIZATION, bearer(admin)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.content[*].loginId").value(org.hamcrest.Matchers.contains(tag + "a_b")));
    }

    @Test
    void keywordSearchIgnoresSurroundingWhitespace() throws Exception {
        User admin = createUser(UserRole.ADMIN);
        String tag = uniqueId("ws");
        createUser(tag + "user", UserRole.USER, DEFAULT_PASSWORD);

        mvc.perform(get("/api/admin/users").param("keyword", "  " + tag + "user  ").header(AUTHORIZATION, bearer(admin)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.content[*].loginId").value(org.hamcrest.Matchers.contains(tag + "user")));
    }

    @Test
    void blankOrPaddedLoginIdInThePathIsNotTrimmedAway() throws Exception {
        User admin = createUser(UserRole.ADMIN);
        User target = createUser(UserRole.USER);

        // 검색 조건만 공백을 정리한다 - 경로의 아이디는 그대로 찾아 없는 사용자로 답한다 (500 이 아니라)
        mvc.perform(post("/api/admin/users/{loginId}/disable", " ").header(AUTHORIZATION, bearer(admin)))
                .andExpect(status().isNotFound());
        mvc.perform(post("/api/admin/users/{loginId}/disable", " " + target.getLoginId() + " ")
                        .header(AUTHORIZATION, bearer(admin)))
                .andExpect(status().isNotFound());
    }

    /** 같은 사용자를 두 트랜잭션이 고칠 때(예: 본인 비밀번호 변경 vs 관리자 중지/역할 변경) 서로의 변경을 덮어쓰지 않는다 */
    @Test
    void ownPasswordChangeDoesNotRevertConcurrentAdminDisableAndRoleChange() {
        User created = createUser(UserRole.USER);
        TransactionTemplate outer = new TransactionTemplate(transactionManager);
        TransactionTemplate adminTx = new TransactionTemplate(transactionManager);
        adminTx.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);

        outer.executeWithoutResult(status -> {
            User mine = userRepository.findById(created.getId()).orElseThrow();

            adminTx.executeWithoutResult(s -> {
                User target = userRepository.findById(created.getId()).orElseThrow();
                target.disable();
                target.changeRole(UserRole.ADMIN);
            });

            mine.changeOwnPassword("{noop}changed");
        });

        User after = userRepository.findById(created.getId()).orElseThrow();
        assertThat(after.isEnabled()).isFalse();
        assertThat(after.getRole()).isEqualTo(UserRole.ADMIN);
        assertThat(after.getPassword()).isEqualTo("{noop}changed");
    }

    // ---------------- 권한 변경 (PATCH /api/admin/users/{loginId}/role) ----------------

    @Nested
    class RoleChange {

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
            return refreshCookie(login(user, DEFAULT_PASSWORD).andExpect(status().isOk()).andReturn());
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
        void sameRoleIsNoOpAndKeepsSessions() throws Exception {
            User admin = createUser(UserRole.ADMIN);
            User target = createUser(UserRole.USER);
            Cookie cookie = loginRefreshCookie(target);
            changeRole(admin, target, UserRole.USER).andExpect(status().isOk());
            refresh(cookie).andExpect(status().isOk());
        }

        @Test
        void roleChangeRevokesRefreshTokens() throws Exception {
            User admin = createUser(UserRole.ADMIN);
            User target = createUser(UserRole.USER);
            Cookie cookie = loginRefreshCookie(target);
            changeRole(admin, target, UserRole.ADMIN).andExpect(status().isOk());
            refresh(cookie).andExpect(status().isUnauthorized());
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

    // ---------------- 강등 관리자 개인정보 조회 2차 방어 (ActiveAdminGuard) ----------------

    @Nested
    class ActiveAdminGuardForPersonalData {

        private String demotedAdminToken() {
            User admin = createUser(UserRole.ADMIN);
            String token = bearer(admin);
            jdbcTemplate.update("UPDATE users SET role = 'USER' WHERE id = ?", admin.getId());
            return token;
        }

        @Test
        void demotedAdminCannotListUsers() throws Exception {
            mvc.perform(get("/api/admin/users").header(AUTHORIZATION, demotedAdminToken()))
                    .andExpect(status().isForbidden());
        }

        @Test
        void demotedAdminCannotReadAuditLogs() throws Exception {
            mvc.perform(get("/api/admin/audit-logs").header(AUTHORIZATION, demotedAdminToken()))
                    .andExpect(status().isForbidden());
        }
    }
}
