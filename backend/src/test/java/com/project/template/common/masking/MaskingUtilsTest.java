package com.project.template.common.masking;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class MaskingUtilsTest {

    @Test
    void maskName() {
        assertThat(MaskingUtils.maskName("홍길동")).isEqualTo("홍*동");
        assertThat(MaskingUtils.maskName("홍길")).isEqualTo("홍*");
        assertThat(MaskingUtils.maskName("남궁민수")).isEqualTo("남**수");
        assertThat(MaskingUtils.maskName(null)).isNull();
    }

    @Test
    void maskFields() {
        assertThat(MaskingUtils.maskPhone("010-1234-5678")).isEqualTo("010-****-5678");
        assertThat(MaskingUtils.maskPhone("01012345678")).isEqualTo("010-****-5678");
        assertThat(MaskingUtils.maskPhone("02-123-4567")).isEqualTo("02-***-4567");
        assertThat(MaskingUtils.maskEmail("americano@a.com")).isEqualTo("am*******@a.com");
        assertThat(MaskingUtils.maskRrn("900101-1234567")).isEqualTo("900101-1******");
        assertThat(MaskingUtils.maskCardNumber("1234-5678-9012-3456")).isEqualTo("1234-****-****-3456");
        assertThat(MaskingUtils.maskAccount("110-123-456789")).isEqualTo("110-***-***789");
    }

    @Test
    void maskAll_masksPersonalDataAndSecretsInFreeText() {
        String log = """
                {"loginId":"admin","password":"Admin1234!","phone":"010-1234-5678","rrn":"9001011234567",\
                "email":"hong@test.co.kr"} Authorization: Bearer eyJhbGciOi.abc.def ?token=abc&page=1""";

        String masked = MaskingUtils.maskAll(log);

        assertThat(masked)
                .contains("\"password\":\"****\"")
                .contains("010-****-5678")
                .contains("900101-1******")
                .contains("ho***@test.co.kr")
                .contains("Bearer ****")
                .contains("token=****&page=1")
                .doesNotContain("Admin1234!");
    }

    @Test
    void maskAll_doesNotTouchEpochMillisOrIds() {
        assertThat(MaskingUtils.maskAll("ts=1733051234567 id=12345678901234")).isEqualTo("ts=1733051234567 id=12345678901234");
    }

    @Test
    void maskAll_masksSecretJsonValuesContainingEscapedQuotes() {
        String masked = MaskingUtils.maskAll("{\"password\":\"ab\\\"cd1234!\",\"page\":1}");
        assertThat(masked).isEqualTo("{\"password\":\"****\",\"page\":1}");
    }
}
