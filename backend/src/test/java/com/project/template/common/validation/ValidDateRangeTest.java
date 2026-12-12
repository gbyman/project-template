package com.project.template.common.validation;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.LocalDate;

import com.project.template.common.api.DateRangeCondition;
import jakarta.validation.Validation;
import jakarta.validation.Validator;
import org.junit.jupiter.api.Test;

class ValidDateRangeTest {

    @ValidDateRange(maxDays = 31)
    record LimitedRange(LocalDate from, LocalDate toExclusive) implements DateRangeCondition {
    }

    @Test
    void validatesOrderAndMaxDays() {
        try (var factory = Validation.buildDefaultValidatorFactory()) {
            Validator validator = factory.getValidator();

            assertThat(validator.validate(new LimitedRange(LocalDate.of(2026, 12, 1), LocalDate.of(2026, 12, 10)))).isEmpty();
            assertThat(validator.validate(new LimitedRange(null, LocalDate.of(2026, 12, 10)))).isEmpty();

            var inverted = validator.validate(new LimitedRange(LocalDate.of(2026, 12, 10), LocalDate.of(2026, 12, 10)));
            assertThat(inverted).hasSize(1);
            assertThat(inverted.iterator().next().getPropertyPath().toString()).isEqualTo("toExclusive");

            var tooLong = validator.validate(new LimitedRange(LocalDate.of(2026, 1, 1), LocalDate.of(2026, 3, 1)));
            assertThat(tooLong).hasSize(1);
            assertThat(tooLong.iterator().next().getMessage()).contains("31일");
        }
    }
}
