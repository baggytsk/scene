package scene.club;

import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;
import org.springframework.security.access.prepost.PreAuthorize;

/**
 * 그 동아리의 활동 부원만 (동아리 내부 정보 보기). 메서드는 {@code UUID clubId} 매개변수를 갖는다 (ArchUnit이 확인).
 * 동아리가 없거나 지워졌으면 404 {@code CLUB_NOT_FOUND}, 부원이 아니면 403.
 */
@Target(ElementType.METHOD)
@Retention(RetentionPolicy.RUNTIME)
@Documented
@PreAuthorize("@clubAccess.member(authentication, #clubId)")
public @interface RequiresClubMember {
}
