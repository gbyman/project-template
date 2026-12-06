package com.project.template.common.audit;

import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

/** 감사 기록 인터셉터 등록 (명령 모드 - 웹 서버 없음 - 에는 등록하지 않는다) */
@Configuration
@ConditionalOnWebApplication
public class AuditWebConfig implements WebMvcConfigurer {

    private final AuditLogWriter writer;

    public AuditWebConfig(AuditLogWriter writer) {
        this.writer = writer;
    }

    @Bean
    public AuditLogInterceptor auditLogInterceptor() {
        return new AuditLogInterceptor(writer);
    }

    @Override
    public void addInterceptors(InterceptorRegistry registry) {
        registry.addInterceptor(auditLogInterceptor()).addPathPatterns("/api/**");
    }
}
