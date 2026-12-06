package com.project.template;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.UUID;

import com.project.template.common.audit.AuditActions;
import com.project.template.support.AuditRows;
import com.project.template.user.User;
import com.project.template.user.UserRepository;
import com.project.template.user.UserRole;
import com.project.template.user.command.AdminCommandLauncher;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;

/**
 * 명령 모드 전체 기동 (java -jar app.jar create-admin ... 과 같은 경로).
 * 웹 서버 없이 별도 컨텍스트를 띄워 같은 테스트 DB 에 접속한다.
 */
@ExtendWith(OutputCaptureExtension.class)
class AdminCommandIntegrationTest extends IntegrationTestBase {

    @Autowired
    UserRepository userRepository;

    @Autowired
    PasswordEncoder passwordEncoder;

    @Autowired
    JdbcTemplate jdbcTemplate;

    private final ByteArrayOutputStream out = new ByteArrayOutputStream();
    private final ByteArrayOutputStream err = new ByteArrayOutputStream();

    @BeforeEach
    void disableAllAdmins() {
        jdbcTemplate.update("UPDATE users SET enabled = false WHERE role = 'ADMIN'");
    }

    private int run(String stdin, String... commandArgs) {
        String[] args = new String[commandArgs.length + 5];
        System.arraycopy(commandArgs, 0, args, 0, commandArgs.length);
        args[commandArgs.length] = "--spring.profiles.active=test";
        args[commandArgs.length + 1] = "--spring.datasource.url=" + POSTGRES.getJdbcUrl();
        args[commandArgs.length + 2] = "--spring.datasource.username=" + POSTGRES.getUsername();
        args[commandArgs.length + 3] = "--spring.datasource.password=" + POSTGRES.getPassword();
        args[commandArgs.length + 4] = "--logging.level.root=INFO";   // 같은 JVM 의 로깅 설정을 다른 테스트와 같게 유지
        return AdminCommandLauncher.run(ProjectTemplateApplication.class, args,
                new ByteArrayInputStream(stdin.getBytes(StandardCharsets.UTF_8)),
                new PrintStream(out, true, StandardCharsets.UTF_8), new PrintStream(err, true, StandardCharsets.UTF_8));
    }

    private static String uniqueId() {
        return "cmd" + UUID.randomUUID().toString().substring(0, 8);
    }

    @Test
    void createAdminCommandCreatesAdminAndHidesPassword(CapturedOutput output) {
        String loginId = uniqueId();

        int exit = run("Boot1234!x\n", "create-admin", "--login-id=" + loginId, "--name=운영 관리자");

        assertThat(exit).as(err.toString(StandardCharsets.UTF_8)).isZero();
        assertThat(out.toString(StandardCharsets.UTF_8)).contains("✔ 관리자 생성 완료: " + loginId);
        User admin = userRepository.findByLoginId(loginId).orElseThrow();
        assertThat(admin.getRole()).isEqualTo(UserRole.ADMIN);
        assertThat(admin.getName()).isEqualTo("운영 관리자");
        assertThat(output.getAll()).doesNotContain("Boot1234!x").doesNotContain("{bcrypt}");
        assertThat(out.toString(StandardCharsets.UTF_8) + err.toString(StandardCharsets.UTF_8))
                .doesNotContain("Boot1234!x");
    }

    @Test
    void secondCreateAdminIsRefused() {
        assertThat(run("Boot1234!x\n", "create-admin", "--login-id=" + uniqueId(), "--name=a")).isZero();

        String second = uniqueId();
        assertThat(run("Boot1234!x\n", "create-admin", "--login-id=" + second, "--name=b")).isEqualTo(1);
        assertThat(err.toString(StandardCharsets.UTF_8)).contains("이미 사용 가능한 관리자가 있습니다");
        assertThat(userRepository.findByLoginId(second)).isEmpty();
    }

    @Test
    void resetAdminPasswordCommandSetsPassword() {
        String loginId = uniqueId();
        assertThat(run("Boot1234!x\n", "create-admin", "--login-id=" + loginId, "--name=a")).isZero();

        int exit = run("Reset5678!y\n", "reset-admin-password", "--login-id=" + loginId);

        assertThat(exit).as(err.toString(StandardCharsets.UTF_8)).isZero();
        assertThat(out.toString(StandardCharsets.UTF_8)).contains("✔ 관리자 비밀번호 재설정 완료: " + loginId);
        assertThat(passwordEncoder.matches("Reset5678!y",
                userRepository.findByLoginId(loginId).orElseThrow().getPassword())).isTrue();
    }

    @Test
    void createAdminCommandIsAudited() {
        String loginId = uniqueId();
        assertThat(run("Boot1234!x\n", "create-admin", "--login-id=" + loginId, "--name=감사")).isZero();

        Map<String, Object> row = AuditRows.latestByTarget(jdbcTemplate, AuditActions.ADMIN_COMMAND, loginId);
        assertThat(row).isNotNull()
                .containsEntry("actor_login_id", "command").containsEntry("target_type", "USER")
                .containsEntry("detail", "create-admin").containsEntry("result", "SUCCESS");
        assertThat(row.get("actor_id")).isNull();
        assertThat(row.get("client_ip")).isNull();
    }

    @Test
    void failedCommandIsAudited() {
        String loginId = uniqueId();
        userRepository.save(new User(loginId, passwordEncoder.encode("Boot1234!x"), "일반", null, null, UserRole.USER));

        assertThat(run("Reset5678!y\n", "reset-admin-password", "--login-id=" + loginId)).isEqualTo(1);

        Map<String, Object> row = AuditRows.latestByTarget(jdbcTemplate, AuditActions.ADMIN_COMMAND, loginId);
        assertThat(row).isNotNull()
                .containsEntry("detail", "reset-admin-password").containsEntry("result", "FAILURE");
    }
}
