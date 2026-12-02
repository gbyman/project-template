package com.fde.template;

import java.util.TimeZone;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.ConfigurationPropertiesScan;

@SpringBootApplication
@ConfigurationPropertiesScan
public class FdeTemplateApplication {

    public static void main(String[] args) {
        // 시간 정책: 서버/DB/JVM 모두 KST 로 통일 (docs/CONVENTIONS.md - 시간 정책)
        TimeZone.setDefault(TimeZone.getTimeZone("Asia/Seoul"));
        SpringApplication.run(FdeTemplateApplication.class, args);
    }
}
