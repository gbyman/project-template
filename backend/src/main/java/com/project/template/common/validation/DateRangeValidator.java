package com.project.template.common.validation;

import java.time.LocalDate;

import com.project.template.common.api.DateRangeCondition;
import com.project.template.common.util.DateTimeUtils;
import jakarta.validation.ConstraintValidator;
import jakarta.validation.ConstraintValidatorContext;

public class DateRangeValidator implements ConstraintValidator<ValidDateRange, DateRangeCondition> {

    private int maxDays;
    private String message;

    @Override
    public void initialize(ValidDateRange annotation) {
        this.maxDays = annotation.maxDays();
        this.message = annotation.message();
    }

    @Override
    public boolean isValid(DateRangeCondition value, ConstraintValidatorContext context) {
        if (value == null) {
            return true;
        }
        LocalDate from = value.from();
        LocalDate toExclusive = value.toExclusive();
        if (from == null || toExclusive == null) {
            return true;
        }
        if (!from.isBefore(toExclusive)) {
            bindToField(context, message);
            return false;
        }
        if (maxDays > 0 && DateTimeUtils.daysBetween(from, toExclusive) > maxDays) {
            bindToField(context, "조회 기간은 최대 %d일 이내여야 합니다.".formatted(maxDays));
            return false;
        }
        return true;
    }

    private static void bindToField(ConstraintValidatorContext context, String msg) {
        context.disableDefaultConstraintViolation();
        context.buildConstraintViolationWithTemplate(msg)
                .addPropertyNode("toExclusive")
                .addConstraintViolation();
    }
}
