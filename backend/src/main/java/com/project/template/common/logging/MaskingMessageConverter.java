package com.project.template.common.logging;

import ch.qos.logback.classic.pattern.MessageConverter;
import ch.qos.logback.classic.spi.ILoggingEvent;
import com.project.template.common.masking.MaskingUtils;

/**
 * logback 텍스트 로그용 마스킹 변환기. logback-spring.xml 에서 {@code %mask} 로 사용.
 * 개발자가 실수로 개인정보를 로그에 남겨도 파일/콘솔에는 마스킹된 값만 기록된다.
 */
public class MaskingMessageConverter extends MessageConverter {

    @Override
    public String convert(ILoggingEvent event) {
        return MaskingUtils.maskAll(super.convert(event));
    }
}
