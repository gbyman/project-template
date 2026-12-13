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

    @Test
    void lengthAndTruncateCountCodePointsSoEmojiAreNeverSplit() {
        String emoji = "\uD83D\uDE00";   // 😀 - UTF-16 두 단위, 한 글자
        assertThat(Texts.length("a" + emoji + "b")).isEqualTo(3);
        assertThat(Texts.length(null)).isZero();

        assertThat(Texts.truncate("a" + emoji + "b", 2)).isEqualTo("a" + emoji);
        assertThat(Texts.truncate(emoji + emoji, 1)).isEqualTo(emoji);
        assertThat(Texts.truncate("abc", 3)).isEqualTo("abc");
        assertThat(Texts.truncate(null, 3)).isNull();
    }
}
