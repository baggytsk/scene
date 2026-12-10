package scene.club;

import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * {@code UUID clubId}를 받지만 동아리 권한을 일부러 검사하지 않는 서비스 메서드 (예: 공개 미리보기).
 * 이유를 적는다. 없으면 ArchUnit이 CI에서 실패시킨다.
 */
@Target(ElementType.METHOD)
@Retention(RetentionPolicy.RUNTIME)
@Documented
public @interface NoClubPermission {

    /** 검사하지 않는 이유 */
    String value();
}
