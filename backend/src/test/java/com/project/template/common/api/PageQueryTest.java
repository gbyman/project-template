package com.project.template.common.api;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Set;

import com.project.template.batch.dto.BatchDtos.BatchExecutionSearch;
import com.project.template.common.audit.dto.AuditLogDtos.AuditLogSearch;
import jakarta.validation.Validation;
import jakarta.validation.Validator;
import org.junit.jupiter.api.Test;

class PageQueryTest {

    @Test
    void clampsNegativeAndExcessivePageAndSizeToProtectDbFromDeepOffset() {
        PageQuery defaults = new PageQuery(-5, 0, null, null);
        assertThat(defaults.page()).isZero();
        assertThat(defaults.size()).isEqualTo(20);
        assertThat(defaults.offset()).isZero();
        assertThat(defaults.direction()).isEqualTo("DESC");

        PageQuery hugeOffset = new PageQuery(Integer.MAX_VALUE, 50_000, null, "asc");
        assertThat(hugeOffset.size()).isEqualTo(PageQuery.MAX_SIZE);
        assertThat(hugeOffset.offset()).isLessThanOrEqualTo(PageQuery.MAX_OFFSET);
        assertThat(hugeOffset.asc()).isTrue();

        PageQuery hugePageNormalSize = new PageQuery(999_999, 20, null, null);
        assertThat(hugePageNormalSize.page()).isEqualTo(PageQuery.MAX_PAGE);
        assertThat(hugePageNormalSize.offset()).isEqualTo((long) PageQuery.MAX_PAGE * 20);
    }

    @Test
    void safeSortRejectsUnlistedAndInjectionPayloads() {
        Set<String> allowed = Set.of("createdAt", "title");
        PageQuery injection = new PageQuery(0, 20, "createdAt; DROP TABLE users--", "DESC");
        assertThat(injection.safeSort(allowed, "createdAt")).isEqualTo("createdAt");

        PageQuery valid = new PageQuery(0, 20, "title", "ASC");
        assertThat(valid.safeSort(allowed, "createdAt")).isEqualTo("title");
    }

    @Test
    void searchDtosEnforceMaxLengths() {
        try (var factory = Validation.buildDefaultValidatorFactory()) {
            Validator validator = factory.getValidator();
            var longAudit = new AuditLogSearch(null, null, "a".repeat(51), "b".repeat(51), null, "c".repeat(101));
            assertThat(validator.validate(longAudit)).hasSize(3);

            var longBatch = new BatchExecutionSearch("j".repeat(101), null, null, null);
            assertThat(validator.validate(longBatch)).hasSize(1);
        }
    }
}
