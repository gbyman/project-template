package com.project.template.config;

import com.project.template.ProjectTemplateApplication;
import io.swagger.v3.oas.models.Components;
import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.info.Info;
import io.swagger.v3.oas.models.security.SecurityRequirement;
import io.swagger.v3.oas.models.security.SecurityScheme;
import org.springdoc.core.models.GroupedOpenApi;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Swagger UI: /swagger-ui.html, OpenAPI JSON: /v3/api-docs
 * 프론트는 /v3/api-docs/contract에서 TypeScript 타입을 생성한다.
 */
@Configuration
public class OpenApiConfig {

    private static final String BEARER = "bearerAuth";

    @Bean
    public OpenAPI openAPI() {
        return new OpenAPI()
                .info(new Info().title("Project Template API").version("v1")
                        .description("공통 응답 포맷: ApiResponse { success, data, error, traceId, timestamp }"))
                .components(new Components().addSecuritySchemes(BEARER,
                        new SecurityScheme().type(SecurityScheme.Type.HTTP).scheme("bearer").bearerFormat("JWT")))
                .addSecurityItem(new SecurityRequirement().addList(BEARER));
    }

    @Bean
    GroupedOpenApi allApi() {
        return GroupedOpenApi.builder().group("all").pathsToMatch("/api/**").build();
    }

    @Bean
    GroupedOpenApi contractApi() {
        return GroupedOpenApi.builder().group("contract").pathsToMatch("/api/**")
                .packagesToExclude(ProjectTemplateApplication.class.getPackageName() + ".sample")
                .build();
    }
}
