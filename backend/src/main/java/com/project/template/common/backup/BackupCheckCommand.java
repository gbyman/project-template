package com.project.template.common.backup;

import java.io.PrintStream;

import org.springframework.boot.WebApplicationType;
import org.springframework.boot.builder.SpringApplicationBuilder;

/** 복원된 DB와 파일을 웹 서버·스케줄러·마이그레이션 없이 확인한다. */
public final class BackupCheckCommand {

    private BackupCheckCommand() {
    }

    public static boolean isCommand(String[] args) {
        return args.length > 0 && "verify-backup".equals(args[0]);
    }

    public static int run(Class<?> source, String[] args, PrintStream out, PrintStream err) {
        if (args.length != 1) {
            err.println("사용법: verify-backup");
            return 1;
        }
        try (var context = new SpringApplicationBuilder(source)
                .web(WebApplicationType.NONE)
                .profiles("command")
                .run("--spring.main.banner-mode=off", "--spring.flyway.enabled=false",
                        "--app.scheduling.enabled=false", "--logging.level.root=WARN")) {
            var result = context.getBean(BackupCheckService.class).verify();
            out.printf("✔ 복원 데이터 검증 통과 (첨부파일 %d, 암호화 컬럼 %d, 감사 로그 %d)%n",
                    result.attachments(), result.encryptedValues(), result.auditRows());
            return 0;
        } catch (RuntimeException e) {
            if (e instanceof BackupCheckService.VerificationException) {
                err.println(e.getMessage());
            } else {
                err.println("복원 점검 실패: 복원 DB, 애플리케이션 이미지 및 키 설정을 확인하세요.");
            }
            return 1;
        }
    }
}
