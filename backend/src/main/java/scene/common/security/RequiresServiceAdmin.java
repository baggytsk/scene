package scene.common.security;

import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;
import org.springframework.security.access.prepost.PreAuthorize;

/**
 * 서비스 관리자만 (FN-51). 경로 규칙 {@code /admin/**}과 함께 둘 다 건다: 경로를 잘못 열어도 메서드가 막는다.
 * 권한은 매 요청 DB에서 읽은 값이다 ({@link MemberStatusReader}).
 */
@Target(ElementType.METHOD)
@Retention(RetentionPolicy.RUNTIME)
@Documented
@PreAuthorize("hasAuthority('" + SceneAuthorities.SERVICE_ADMIN + "')")
public @interface RequiresServiceAdmin {
}
