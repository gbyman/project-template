package com.project.template.user.command;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;

import com.project.template.user.PasswordPolicy;
import org.junit.jupiter.api.Test;

/**
 * 명령 모드 입력 검사 - Spring 을 띄우기 전에 끝나야 한다.
 * source 로 Object.class 를 넘기므로 실수로 기동하면 다른 오류로 실패한다.
 */
class AdminCommandLauncherTest {

    private final ByteArrayOutputStream out = new ByteArrayOutputStream();
    private final ByteArrayOutputStream err = new ByteArrayOutputStream();

    private static InputStream stdin(String text) {
        return new ByteArrayInputStream(text.getBytes(StandardCharsets.UTF_8));
    }

    private int run(String stdin, String... args) {
        return AdminCommandLauncher.run(Object.class, args, stdin(stdin),
                new PrintStream(out, true, StandardCharsets.UTF_8), new PrintStream(err, true, StandardCharsets.UTF_8));
    }

    private String err() {
        return err.toString(StandardCharsets.UTF_8);
    }

    private String out() {
        return out.toString(StandardCharsets.UTF_8);
    }

    @Test
    void isCommandRecognizesBothCommands() {
        assertThat(AdminCommandLauncher.isCommand(new String[]{"create-admin"})).isTrue();
        assertThat(AdminCommandLauncher.isCommand(new String[]{"reset-admin-password", "--login-id=a"})).isTrue();
        assertThat(AdminCommandLauncher.isCommand(new String[]{})).isFalse();
        assertThat(AdminCommandLauncher.isCommand(new String[]{"--spring.profiles.active=x"})).isFalse();
    }

    @Test
    void stripsCarriageReturnFromStdin() {
        assertThat(AdminCommandLauncher.readPassword(stdin("Admin1234!\r\nnext\n"))).contains("Admin1234!");
        assertThat(AdminCommandLauncher.readPassword(stdin("Admin1234!"))).contains("Admin1234!");
    }

    @Test
    void emptyStdinIsRefusedBeforeBoot() {
        assertThat(run("", "create-admin", "--login-id=admin", "--name=x")).isEqualTo(1);
        assertThat(err()).contains("표준입력 첫 줄에서 비밀번호를 읽지 못했습니다.");

        assertThat(run("\n", "reset-admin-password", "--login-id=admin")).isEqualTo(1);
        assertThat(AdminCommandLauncher.readPassword(stdin("\r\n"))).isEmpty();
    }

    @Test
    void ruleViolationIsRefusedBeforeBoot() {
        assertThat(run("short\n", "create-admin", "--login-id=admin", "--name=x")).isEqualTo(1);
        assertThat(err()).contains(PasswordPolicy.RULE_MESSAGE).doesNotContain("short");
        assertThat(out()).doesNotContain("short");
    }

    @Test
    void passwordEqualToLoginIdIsRefused() {
        assertThat(run("admin12345\n", "create-admin", "--login-id=admin12345", "--name=x")).isEqualTo(1);
        assertThat(err()).contains(PasswordPolicy.SAME_AS_LOGIN_ID_MESSAGE);
    }

    @Test
    void missingOptionsPrintUsage() {
        assertThat(run("Admin1234!\n", "create-admin", "--login-id=admin")).isEqualTo(1);
        assertThat(err()).contains("사용법:");

        err.reset();
        assertThat(run("Admin1234!\n", "reset-admin-password")).isEqualTo(1);
        assertThat(err()).contains("사용법:");
    }

    @Test
    void invalidLoginIdIsRefused() {
        assertThat(run("Admin1234!\n", "create-admin", "--login-id=a b", "--name=x")).isEqualTo(1);
        assertThat(err()).contains("아이디는 영문");
    }
}
