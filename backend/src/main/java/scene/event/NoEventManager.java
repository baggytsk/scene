package scene.event;

import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * {@code UUID eventId}를 받지만 행사 관리자 검사가 필요 없는 메서드 (예: 공개 상세). 이유를 적는다.
 * 아무것도 하지 않는다: ArchUnit이 검사를 빠뜨린 것과 일부러 뺀 것을 가르는 표시다.
 */
@Target(ElementType.METHOD)
@Retention(RetentionPolicy.RUNTIME)
@Documented
public @interface NoEventManager {

    String value();
}
