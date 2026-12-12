package com.project.template.common.audit.archive;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;
import org.springframework.validation.annotation.Validated;

@Validated
@ConfigurationProperties("app.audit-archive")
public record AuditArchiveProperties(String directory, @DefaultValue("1000") @Min(1) @Max(10000) int rowsPerFile) {
}
