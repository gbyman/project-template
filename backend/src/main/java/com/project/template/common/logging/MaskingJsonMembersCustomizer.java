package com.project.template.common.logging;

import com.project.template.common.masking.MaskingUtils;
import org.springframework.boot.json.JsonWriter;
import org.springframework.boot.logging.structured.StructuredLoggingJsonMembersCustomizer;

/**
 * JSON(structured) 로그의 모든 문자열 값에 개인정보 마스킹 적용.
 * application.yml: {@code logging.structured.json.customizer} 로 등록.
 */
public class MaskingJsonMembersCustomizer implements StructuredLoggingJsonMembersCustomizer<Object> {

    @Override
    public void customize(JsonWriter.Members<Object> members) {
        members.applyingValueProcessor(
                JsonWriter.ValueProcessor.of(String.class, MaskingJsonMembersCustomizer::mask));
    }

    private static String mask(String value) {
        return value == null ? null : MaskingUtils.maskAll(value);
    }
}
