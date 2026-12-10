package scene.user;

import jakarta.validation.Constraint;
import jakarta.validation.ConstraintValidator;
import jakarta.validation.ConstraintValidatorContext;
import jakarta.validation.Payload;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;
import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;

/**
 * 전역 닉네임 규칙 (FN-1): 2~12자 · 한글(완성형) · 영문 · 숫자만 · 금지어 없음.
 * 정규화({@link ProfileText#clean}) 뒤의 값에 건다. 빈 값은 {@code @NotNull}이 따로 본다.
 * 중복(대소문자 무시)은 DB를 봐야 해서 서비스가 확인한다.
 */
@Target({ElementType.FIELD, ElementType.PARAMETER, ElementType.RECORD_COMPONENT})
@Retention(RetentionPolicy.RUNTIME)
@Constraint(validatedBy = Nickname.Validator.class)
public @interface Nickname {

    String message() default "닉네임은 2~12자 한글 · 영문 · 숫자만 쓸 수 있습니다.";

    Class<?>[] groups() default {};

    Class<? extends Payload>[] payload() default {};

    final class Validator implements ConstraintValidator<Nickname, String> {

        private static final Pattern ALLOWED = Pattern.compile("[가-힣A-Za-z0-9]{2,12}");
        /** 사칭 · 운영 혼동. 대소문자 무시, 포함 검사. 욕설 목록은 신고가 쌓이면 더한다 */
        static final List<String> FORBIDDEN = List.of("관리자", "운영자", "scene", "admin");

        @Override
        public boolean isValid(String value, ConstraintValidatorContext context) {
            if (value == null) {
                return true;
            }
            if (!ALLOWED.matcher(value).matches()) {
                return false;
            }
            String lower = value.toLowerCase(Locale.ROOT);
            if (FORBIDDEN.stream().anyMatch(lower::contains)) {
                context.disableDefaultConstraintViolation();
                context.buildConstraintViolationWithTemplate("쓸 수 없는 단어가 들어 있습니다.").addConstraintViolation();
                return false;
            }
            return true;
        }
    }
}
