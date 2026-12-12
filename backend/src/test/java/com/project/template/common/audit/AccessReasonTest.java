package com.project.template.common.audit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;

import com.project.template.common.exception.BusinessException;
import org.junit.jupiter.api.Test;

/** 개인정보 다운로드 사유 헤더 (X-Access-Reason, UTF-8 percent-encoding) */
class AccessReasonTest {

    private static String encode(String value) {
        return URLEncoder.encode(value, StandardCharsets.UTF_8).replace("+", "%20");
    }

    private static void assertRejected(String header, String message) {
        assertThatThrownBy(() -> AccessReason.require(header))
                .isInstanceOfSatisfying(BusinessException.class, e -> {
                    assertThat(e.getErrorCode().code()).isEqualTo("C001");
                    assertThat(e.getFieldErrors()).hasSize(1);
                    assertThat(e.getFieldErrors().getFirst().field()).isEqualTo("reason");
                    assertThat(e.getFieldErrors().getFirst().reason()).isEqualTo(message);
                });
    }

    @Test
    void decodesKoreanAndSpaces() {
        assertThat(AccessReason.require(encode("  감사 대응 요청  "))).isEqualTo("감사 대응 요청");
    }

    @Test
    void removesControlCharactersBeforeCheckingLength() {
        String reason = "가".repeat(500);
        assertThat(AccessReason.require(encode("\u0000 " + reason + "\r\n"))).isEqualTo(reason);
    }

    @Test
    void missingIsRejected() {
        assertRejected(null, AccessReason.MISSING_MESSAGE);
        assertRejected("", AccessReason.MISSING_MESSAGE);
        assertRejected("%20%20", AccessReason.MISSING_MESSAGE);
        assertRejected(encode("\u0001 \r\n\u00a0"), AccessReason.MISSING_MESSAGE);
        assertThat(AccessReason.MISSING_MESSAGE).isEqualTo("개인정보 다운로드 사유를 입력하세요.");
    }

    @Test
    void exactly500IsAccepted() {
        assertThat(AccessReason.require(encode("가".repeat(500)))).hasSize(500);
    }

    @Test
    void over500IsRejected() {
        assertRejected(encode("가".repeat(501)), "사유는 500자 이하여야 합니다.");
    }

    @Test
    void malformedEncodingIsRejectedAsMissing() {
        assertRejected("%E0%A4%A", AccessReason.MISSING_MESSAGE);
    }
}
