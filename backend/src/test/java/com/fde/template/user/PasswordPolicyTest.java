package com.fde.template.user;

import static org.assertj.core.api.Assertions.assertThat;

import jakarta.validation.ConstraintViolation;
import jakarta.validation.Validation;
import jakarta.validation.Validator;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class PasswordPolicyTest {

    @ParameterizedTest
    @ValueSource(strings = {"abcdefghij1", "1234567890!", "abcdefghi!", "Admin1234!"})
    void acceptsTwoKinds(String password) {
        assertThat(PasswordPolicy.violation(password)).isEmpty();
    }

    @ParameterizedTest
    @ValueSource(strings = {"abcdefghijk", "12345678901", "!!!!!!!!!!!", "Abc123!", "a         "})
    void rejectsShortOrSingleKind(String password) {
        assertThat(PasswordPolicy.violation(password)).contains(PasswordPolicy.RULE_MESSAGE);
    }

    @Test
    void rejects101Chars() {
        assertThat(PasswordPolicy.violation("a1".repeat(50))).isEmpty();
        assertThat(PasswordPolicy.violation("a1".repeat(50) + "b")).contains(PasswordPolicy.RULE_MESSAGE);
    }

    @Test
    void rejectsNull() {
        assertThat(PasswordPolicy.violation(null)).contains(PasswordPolicy.RULE_MESSAGE);
    }

    @Test
    void rejectsSameAsLoginId() {
        assertThat(PasswordPolicy.violation("admin12345", "admin12345"))
                .contains(PasswordPolicy.SAME_AS_LOGIN_ID_MESSAGE);
        assertThat(PasswordPolicy.violation("admin12345", "admin")).isEmpty();
        assertThat(PasswordPolicy.violation("short", "short")).contains(PasswordPolicy.RULE_MESSAGE);
    }

    record Form(@Password String password) {
    }

    @Test
    void annotationUsesSameRule() {
        try (var factory = Validation.buildDefaultValidatorFactory()) {
            Validator validator = factory.getValidator();
            Set<ConstraintViolation<Form>> violations = validator.validate(new Form("abc"));
            assertThat(violations).singleElement()
                    .extracting(ConstraintViolation::getMessage).isEqualTo(PasswordPolicy.RULE_MESSAGE);
            assertThat(validator.validate(new Form(null))).isEmpty();
            assertThat(validator.validate(new Form("Admin1234!"))).isEmpty();
        }
    }
}
