package com.fde.template.user;

import static org.springframework.http.HttpHeaders.AUTHORIZATION;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fde.template.ApiIntegrationTestBase;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.ResultActions;

/** 관리자 계정 잠금 해제: POST /api/admin/users/{loginId}/unlock (ADMIN 전용) */
class UserAdminIntegrationTest extends ApiIntegrationTestBase {

    private static final int MAX_FAILURES = 5;

    private ResultActions login(User user, String password) throws Exception {
        return mvc.perform(post("/api/auth/login")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"loginId\":\"%s\",\"password\":\"%s\"}".formatted(user.getLoginId(), password)));
    }

    private void failTimes(User user, int times) throws Exception {
        for (int i = 0; i < times; i++) {
            login(user, "wrong-password");
        }
    }

    private ResultActions unlock(User caller, String loginId) throws Exception {
        return mvc.perform(post("/api/admin/users/{loginId}/unlock", loginId).header(AUTHORIZATION, bearer(caller)));
    }

    @Test
    void adminUnlocksLockedAccount() throws Exception {
        User locked = createUser(UserRole.USER);
        failTimes(locked, MAX_FAILURES);
        login(locked, DEFAULT_PASSWORD).andExpect(status().isTooManyRequests());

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
        login(locked, DEFAULT_PASSWORD).andExpect(status().isTooManyRequests());
    }

    @Test
    void unknownLoginIdIs404() throws Exception {
        unlock(createUser(UserRole.ADMIN), "no-such-user")
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.error.code").value("C404"));
    }
}
