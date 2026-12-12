package com.project.template.user.command;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Pattern;

import com.project.template.common.audit.AuditEvent;
import com.project.template.common.audit.AuditLogWriter;
import com.project.template.common.audit.AuditResult;
import com.project.template.common.util.Texts;
import com.project.template.user.PasswordPolicy;
import com.project.template.user.User;
import org.springframework.boot.DefaultApplicationArguments;
import org.springframework.boot.WebApplicationType;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.core.NestedExceptionUtils;

/**
 * 명령 모드 - 같은 이미지로 웹 서버 없이 한 번 실행하고 끝난다.
 * <pre>
 * java -jar app.jar create-admin --login-id=admin --name=관리자          (비밀번호: 표준입력 첫 줄)
 * java -jar app.jar reset-admin-password --login-id=admin              (새 비밀번호: 표준입력 첫 줄)
 * </pre>
 * 비밀번호는 인자·환경변수로 받지 않는다 (셸 히스토리·docker inspect·로그에 남지 않게).
 * 입력 검사는 Spring 기동 전에 끝내고, DB 검사는 {@link AdminAccountService} 가 한다. 종료 코드: 성공 0, 그 외 1.
 */
public final class AdminCommandLauncher {

    static final String CREATE_ADMIN = "create-admin";
    static final String RESET_ADMIN_PASSWORD = "reset-admin-password";
    private static final Set<String> COMMANDS = Set.of(CREATE_ADMIN, RESET_ADMIN_PASSWORD);
    private static final Pattern LOGIN_ID = Pattern.compile(User.LOGIN_ID_REGEX);

    static final String USAGE = "사용법: create-admin --login-id=<id> --name=<이름> | reset-admin-password --login-id=<id>"
            + " (비밀번호는 표준입력 첫 줄)";
    static final String EMPTY_STDIN = "표준입력 첫 줄에서 비밀번호를 읽지 못했습니다.";

    private AdminCommandLauncher() {
    }

    public static boolean isCommand(String[] args) {
        return args.length > 0 && COMMANDS.contains(args[0]);
    }

    /** 표준입력 첫 줄 (끝의 \r 제거). 비어 있으면 empty */
    public static Optional<String> readPassword(InputStream in) {
        try {
            String line = new BufferedReader(new InputStreamReader(in, StandardCharsets.UTF_8)).readLine();
            if (line != null && line.endsWith("\r")) {
                line = line.substring(0, line.length() - 1);
            }
            return Optional.ofNullable(line).filter(s -> !s.isEmpty());
        } catch (IOException e) {
            return Optional.empty();
        }
    }

    /**
     * @param source {@code @SpringBootApplication} 클래스 (이름을 하드코딩하지 않는다 - make init 이 바꾼다)
     * @param args   명령 + 옵션. {@code --spring.*} 같은 Spring 인자도 그대로 넘어간다
     */
    public static int run(Class<?> source, String[] args, InputStream in, PrintStream out, PrintStream err) {
        DefaultApplicationArguments arguments = new DefaultApplicationArguments(args);
        List<String> nonOptions = arguments.getNonOptionArgs();
        String command = nonOptions.isEmpty() ? null : nonOptions.getFirst();
        String loginId = option(arguments, "login-id");
        String name = option(arguments, "name");
        if (command == null || !COMMANDS.contains(command) || loginId == null
                || (CREATE_ADMIN.equals(command) && name == null)) {
            err.println(USAGE);
            return 1;
        }
        if (!LOGIN_ID.matcher(loginId).matches()) {
            err.println(User.LOGIN_ID_MESSAGE);
            return 1;
        }
        Optional<String> password = readPassword(in);
        if (password.isEmpty()) {
            err.println(EMPTY_STDIN);
            return 1;
        }
        Optional<String> violation = PasswordPolicy.violation(password.get(), loginId);
        if (violation.isPresent()) {
            err.println(violation.get());
            return 1;
        }
        return execute(source, args, command, loginId, name, password.get(), out, err);
    }

    private static int execute(Class<?> source, String[] args, String command, String loginId, String name,
                               String password, PrintStream out, PrintStream err) {
        try (ConfigurableApplicationContext context = new SpringApplicationBuilder(source)
                .web(WebApplicationType.NONE)
                .profiles("command")
                .properties("spring.main.banner-mode=off",
                        "app.scheduling.enabled=false",
                        "logging.level.root=WARN",
                        "logging.level." + source.getPackageName() + "=INFO")
                .run(args)) {
            AdminAccountService service = context.getBean(AdminAccountService.class);
            // 운영 명령도 감사 로그에 남긴다 (행위자 'command', 웹 요청이 아니므로 IP 없음)
            AuditLogWriter audit = context.getBean(AuditLogWriter.class);
            try {
                if (CREATE_ADMIN.equals(command)) {
                    service.createFirstAdmin(loginId, name, password);
                    out.println("✔ 관리자 생성 완료: " + loginId);
                } else {
                    service.resetAdminPassword(loginId, password);
                    out.println("✔ 관리자 비밀번호 재설정 완료: " + loginId);
                }
            } catch (RuntimeException e) {
                audit.write(AuditEvent.command(command, loginId, AuditResult.FAILURE));
                throw e;
            }
            audit.write(AuditEvent.command(command, loginId, AuditResult.SUCCESS));
            return 0;
        } catch (AdminCommandException e) {
            err.println(e.getMessage());
            return 1;
        } catch (RuntimeException e) {
            err.println("실행 실패 (DB 접속·설정 확인): " + rootMessage(e));
            return 1;
        }
    }

    private static String option(DefaultApplicationArguments arguments, String name) {
        List<String> values = arguments.getOptionValues(name);
        return values == null || values.isEmpty() ? null : Texts.blankToNull(values.getFirst());
    }

    private static String rootMessage(Throwable e) {
        Throwable root = NestedExceptionUtils.getMostSpecificCause(e);
        return root.getClass().getSimpleName() + ": " + root.getMessage();
    }
}
