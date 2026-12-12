package com.project.template.common.logging;

import ch.qos.logback.classic.spi.IThrowableProxy;
import com.project.template.common.masking.MaskingUtils;
import org.springframework.boot.logging.logback.ExtendedWhitespaceThrowableProxyConverter;

/**
 * logback 텍스트 로그의 스택트레이스 마스킹 ({@code %maskEx}, 기본 {@code %wEx} 대신).
 * 예외 메시지에도 개인정보가 섞인다 (제약 위반의 {@code Key (email)=(...)}, 파싱 오류의 입력값 등).
 */
public class MaskingThrowableConverter extends ExtendedWhitespaceThrowableProxyConverter {

    @Override
    protected String throwableProxyToString(IThrowableProxy tp) {
        return MaskingUtils.maskAll(super.throwableProxyToString(tp));
    }
}
