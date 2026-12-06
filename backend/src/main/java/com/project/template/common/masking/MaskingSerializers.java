package com.project.template.common.masking;

import java.util.function.UnaryOperator;

import tools.jackson.core.JsonGenerator;
import tools.jackson.databind.SerializationContext;
import tools.jackson.databind.ser.std.StdSerializer;

/**
 * 응답 DTO 필드 마스킹용 Jackson 3 serializer.
 * <pre>
 * public record UserResponse(
 *     &#64;JsonSerialize(using = MaskingSerializers.Name.class)  String name,
 *     &#64;JsonSerialize(using = MaskingSerializers.Phone.class) String phone) {}
 * </pre>
 * (import: tools.jackson.databind.annotation.JsonSerialize)
 */
public final class MaskingSerializers {

    private MaskingSerializers() {
    }

    abstract static class Base extends StdSerializer<String> {

        private final UnaryOperator<String> masker;

        Base(UnaryOperator<String> masker) {
            super(String.class);
            this.masker = masker;
        }

        @Override
        public void serialize(String value, JsonGenerator gen, SerializationContext ctxt) {
            gen.writeString(masker.apply(value));
        }
    }

    public static class Name extends Base {
        public Name() {
            super(MaskingUtils::maskName);
        }
    }

    public static class Phone extends Base {
        public Phone() {
            super(MaskingUtils::maskPhone);
        }
    }

    public static class Email extends Base {
        public Email() {
            super(MaskingUtils::maskEmail);
        }
    }

    public static class Rrn extends Base {
        public Rrn() {
            super(MaskingUtils::maskRrn);
        }
    }

    public static class CardNumber extends Base {
        public CardNumber() {
            super(MaskingUtils::maskCardNumber);
        }
    }

    public static class Account extends Base {
        public Account() {
            super(MaskingUtils::maskAccount);
        }
    }
}
