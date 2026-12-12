package com.project.template.common.crypto;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.project.template.config.properties.AppProperties;
import org.junit.jupiter.api.Test;

class AesGcmCipherTest {

    private static final String KEY = "178V/zsG2YMJ3QG6gfohbD4e4k6PoDBbdjluVzs+oEs=";

    private static AesGcmCipher cipher(String key) {
        return new AesGcmCipher(new AppProperties(null, null, new AppProperties.Crypto(key), null, null, null, null, null, null, null));
    }

    @Test
    void encryptDecryptRoundTrip() {
        AesGcmCipher cipher = cipher(KEY);
        String encrypted = cipher.encrypt("010-1234-5678");

        assertThat(encrypted).isNotEqualTo("010-1234-5678");
        assertThat(cipher.decrypt(encrypted)).isEqualTo("010-1234-5678");
    }

    @Test
    void sameInputProducesDifferentCipherText() {
        AesGcmCipher cipher = cipher(KEY);
        assertThat(cipher.encrypt("same")).isNotEqualTo(cipher.encrypt("same"));
    }

    @Test
    void rejectsInvalidKey() {
        assertThatThrownBy(() -> cipher("dG9vLXNob3J0")).isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> cipher("")).isInstanceOf(IllegalStateException.class);
    }

    @Test
    void tooShortCipherTextFailsWithTheDocumentedError() {
        AesGcmCipher cipher = cipher(KEY);
        // 앱 밖에서 들어간 값(빈 문자열, IV 보다 짧은 값) - 원인을 알 수 있는 같은 오류로
        org.assertj.core.api.Assertions.assertThatThrownBy(() -> cipher.decrypt(""))
                .isInstanceOf(IllegalStateException.class);
        org.assertj.core.api.Assertions.assertThatThrownBy(() -> cipher.decrypt("abc="))
                .isInstanceOf(IllegalStateException.class);
    }
}
