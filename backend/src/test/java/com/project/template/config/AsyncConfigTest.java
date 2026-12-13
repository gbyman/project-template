package com.project.template.config;

import static org.assertj.core.api.Assertions.assertThat;

import java.lang.reflect.Method;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;

@ExtendWith(OutputCaptureExtension.class)
class AsyncConfigTest {

    @SuppressWarnings("unused")
    void sendWelcomeMail(String email, String tempPassword) {
    }

    /** @Async 메서드 인자(이메일·임시 비밀번호 등)는 실패 로그에 남기지 않는다 - 메서드와 인자 개수만 */
    @Test
    void uncaughtAsyncFailureDoesNotLogArgumentValues(CapturedOutput output) throws Exception {
        Method method = AsyncConfigTest.class.getDeclaredMethod("sendWelcomeMail", String.class, String.class);

        new AsyncConfig().getAsyncUncaughtExceptionHandler()
                .handleUncaughtException(new IllegalStateException("boom"), method, "kim@example.com", "Tmp!pass99");

        assertThat(output.getAll()).contains("sendWelcomeMail").doesNotContain("kim@example.com").doesNotContain("Tmp!pass99");
    }
}
