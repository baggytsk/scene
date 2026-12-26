package scene.common.moderation;

import jakarta.validation.Constraint;
import jakarta.validation.ConstraintValidator;
import jakarta.validation.ConstraintValidatorContext;
import jakarta.validation.Payload;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;
import java.util.List;

/**
 * 다른 사람에게 공개되는 글자 칸에 단다: 금칙어가 있으면 저장을 막는다 ({@link BlockedWords}).
 * 받는 사람이 정해진 칸(실명 · 가입 이유 · 물품 사용 목적 · 차단 사유 · 신청 답 · 신고 설명)에는 달지 않는다.
 */
@Target({ElementType.FIELD, ElementType.PARAMETER, ElementType.RECORD_COMPONENT})
@Retention(RetentionPolicy.RUNTIME)
@Constraint(validatedBy = {CleanText.TextValidator.class, CleanText.ListValidator.class})
public @interface CleanText {

    String message() default "쓸 수 없는 표현이 있어요.";

    Class<?>[] groups() default {};

    Class<? extends Payload>[] payload() default {};

    final class TextValidator implements ConstraintValidator<CleanText, String> {

        @Override
        public boolean isValid(String value, ConstraintValidatorContext context) {
            return value == null || !BlockedWords.foundIn(value);
        }
    }

    /** 객관식 보기 */
    final class ListValidator implements ConstraintValidator<CleanText, List<String>> {

        @Override
        public boolean isValid(List<String> value, ConstraintValidatorContext context) {
            return value == null || value.stream().noneMatch(v -> v != null && BlockedWords.foundIn(v));
        }
    }
}
