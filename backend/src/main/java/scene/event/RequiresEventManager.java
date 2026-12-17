package scene.event;

import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;
import org.springframework.security.access.prepost.PreAuthorize;

/**
 * 그 행사의 관리자만: 개인 행사는 등록한 사람, 동아리 행사는 주최 동아리(지우지 않은)의 소유자 · {@code CLUB_MANAGE}.
 * 매 요청 지금의 권한으로 본다. 메서드는 {@code UUID eventId} 매개변수를 갖는다 (ArchUnit이 확인).
 * 행사가 없거나 지웠으면 404 {@code EVENT_NOT_FOUND}, 권한이 없으면 403.
 */
@Target(ElementType.METHOD)
@Retention(RetentionPolicy.RUNTIME)
@Documented
@PreAuthorize("@eventAccess.manages(authentication, #eventId)")
public @interface RequiresEventManager {
}
