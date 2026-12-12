package com.project.template;

import java.util.TimeZone;

import com.project.template.common.backup.BackupCheckCommand;
import com.project.template.user.command.AdminCommandLauncher;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.ConfigurationPropertiesScan;

@SpringBootApplication
@ConfigurationPropertiesScan
public class ProjectTemplateApplication {

    public static void main(String[] args) {
        // 시간 정책: 서버/DB/JVM 모두 KST 로 통일 (docs/CONVENTIONS.md - 시간 정책)
        TimeZone.setDefault(TimeZone.getTimeZone("Asia/Seoul"));
        // 명령 모드 (create-admin / reset-admin-password): 웹 서버 없이 실행하고 종료 코드로 끝낸다
        if (AdminCommandLauncher.isCommand(args)) {
            System.exit(AdminCommandLauncher.run(ProjectTemplateApplication.class, args, System.in, System.out, System.err));
        }
        if (BackupCheckCommand.isCommand(args)) {
            System.exit(BackupCheckCommand.run(ProjectTemplateApplication.class, args, System.out, System.err));
        }
        SpringApplication.run(ProjectTemplateApplication.class, args);
    }
}
