package com.project.template.common.crypto;

import jakarta.persistence.AttributeConverter;
import jakarta.persistence.Converter;
import org.springframework.stereotype.Component;

/**
 * JPA 컬럼 자동 암복호화.
 * <pre>
 * &#64;Convert(converter = EncryptedStringConverter.class)
 * private String phone;
 * </pre>
 * Spring Boot 는 Hibernate 에 SpringBeanContainer 를 등록하므로 converter 가 Spring bean 으로
 * 생성되어 {@link AesGcmCipher} 를 주입받을 수 있다.
 * <p>
 * ⚠ MyBatis 로 같은 컬럼을 조회하면 암호문이 그대로 나온다 → 서비스에서 AesGcmCipher.decrypt 호출.
 */
@Component
@Converter
public class EncryptedStringConverter implements AttributeConverter<String, String> {

    private final AesGcmCipher cipher;

    public EncryptedStringConverter(AesGcmCipher cipher) {
        this.cipher = cipher;
    }

    @Override
    public String convertToDatabaseColumn(String attribute) {
        return cipher.encrypt(attribute);
    }

    @Override
    public String convertToEntityAttribute(String dbData) {
        return cipher.decrypt(dbData);
    }
}
