package scene.user;

import jakarta.validation.Constraint;
import jakarta.validation.ConstraintValidator;
import jakarta.validation.ConstraintValidatorContext;
import jakarta.validation.Payload;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;
import java.util.regex.Pattern;

/**
 * 실명 규칙 (ADR-001): 2~20자, 한글(완성형)만 또는 영문만(단어 사이 공백 한 칸). 숫자 · 특수문자 불가.
 * 정규화({@link ProfileText#clean}) 뒤의 값에 건다.
 */
@Target({ElementType.FIELD, ElementType.PARAMETER, ElementType.RECORD_COMPONENT})
@Retention(RetentionPolicy.RUNTIME)
@Constraint(validatedBy = RealName.Validator.class)
public @interface RealName {

    String message() default "실명은 2~20자 한글 또는 영문으로 써 주세요.";

    Class<?>[] groups() default {};

    Class<? extends Payload>[] payload() default {};

    final class Validator implements ConstraintValidator<RealName, String> {

        private static final Pattern ALLOWED = Pattern.compile("[가-힣]{2,20}|[A-Za-z]+( [A-Za-z]+)*");

        @Override
        public boolean isValid(String value, ConstraintValidatorContext context) {
            return value == null
                    || (value.length() >= 2 && value.length() <= 20 && ALLOWED.matcher(value).matches());
        }
    }
}
