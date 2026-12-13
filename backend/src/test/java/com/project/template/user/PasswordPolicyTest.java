package com.project.template.user;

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

    @ParameterizedTest
    @ValueSource(strings = {"\u00a0", "\u2003", "\u3000", "\ufeff"})
    void unicodeWhitespaceDoesNotAddACharacterKind(String space) {
        assertThat(PasswordPolicy.violation("abcdefghij" + space)).contains(PasswordPolicy.RULE_MESSAGE);
        assertThat(PasswordPolicy.violation("abcdefghi1" + space)).isEmpty();
    }

    @Test
    void measuresMinimumLengthInUnicodeCodePoints() {
        assertThat(PasswordPolicy.violation("abcd1" + "🙂".repeat(4))).contains(PasswordPolicy.RULE_MESSAGE);
        assertThat(PasswordPolicy.violation("abcd1" + "🙂".repeat(5))).isEmpty();
    }

    /** bcrypt 는 72바이트까지만 받는다 (넘으면 해시 단계에서 예외 → 500) */
    @Test
    void limitsToBcrypt72Bytes() {
        assertThat(PasswordPolicy.violation("a1".repeat(36))).isEmpty();
        assertThat(PasswordPolicy.violation("a1".repeat(36) + "b")).contains(PasswordPolicy.RULE_MESSAGE);
        assertThat(PasswordPolicy.violation("가".repeat(20) + "a1")).isEmpty();        // 62바이트
        assertThat(PasswordPolicy.violation("가".repeat(24) + "a1")).contains(PasswordPolicy.RULE_MESSAGE);   // 74바이트
    }

    @Test
    void longestAllowedPasswordCanBeHashed() {
        var encoder = org.springframework.security.crypto.factory.PasswordEncoderFactories.createDelegatingPasswordEncoder();
        for (String pw : new String[]{"a1".repeat(36), "가".repeat(23) + "a1!"}) {
            assertThat(PasswordPolicy.violation(pw)).isEmpty();
            assertThat(encoder.matches(pw, encoder.encode(pw))).isTrue();
        }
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
