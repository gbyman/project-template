package com.project.template.common.util;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class TextsTest {

    @Test
    void isBlankTreatsNullEmptyAndWhitespaceAsBlank() {
        assertThat(Texts.isBlank(null)).isTrue();
        assertThat(Texts.isBlank("")).isTrue();
        assertThat(Texts.isBlank(" \t")).isTrue();
        assertThat(Texts.isBlank(" a ")).isFalse();
    }
}
