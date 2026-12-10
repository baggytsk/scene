package scene.club;

import jakarta.validation.Constraint;
import jakarta.validation.ConstraintValidator;
import jakarta.validation.ConstraintValidatorContext;
import jakarta.validation.Payload;
import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/** 대학 동아리는 학교가 있고, 크루는 없다 (DB clubs_school_by_type_check와 같은 규칙). 실패는 {@code schoolId} 칸 */
@Documented
@Constraint(validatedBy = SchoolMatchesType.Validator.class)
@Target(ElementType.TYPE)
@Retention(RetentionPolicy.RUNTIME)
@interface SchoolMatchesType {

    String message() default "동아리는 학교를 고르고, 크루는 학교를 고르지 않습니다.";

    Class<?>[] groups() default {};

    Class<? extends Payload>[] payload() default {};

    class Validator implements ConstraintValidator<SchoolMatchesType, ClubController.CreateClubRequest> {

        @Override
        public boolean isValid(ClubController.CreateClubRequest value, ConstraintValidatorContext context) {
            if (value == null || value.type() == null) {
                return true;
            }
            if ((value.type() == ClubType.CLUB) == (value.schoolId() != null)) {
                return true;
            }
            context.disableDefaultConstraintViolation();
            context.buildConstraintViolationWithTemplate(context.getDefaultConstraintMessageTemplate())
                    .addPropertyNode("schoolId").addConstraintViolation();
            return false;
        }
    }
}
