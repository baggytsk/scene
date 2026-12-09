package scene.support;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;
import org.springframework.security.test.context.support.WithSecurityContext;
import scene.user.UserStatus;

/**
 * "이 상태의 회원으로 요청" 한 줄. 회원과 로그인 세션을 실제로 커밋해서 만들고, 토큰 필터가 넣는 것과 같은 미완성 인증을 넣는다.
 * 그래서 회원 상태 필터가 DB에서 상태 · 세션을 실제로 확인한다 (상태 확인을 건너뛰지 않는다).
 *
 * <p>MockMvc 테스트 전용. 실제 HTTP(RANDOM_PORT)는 서버 스레드가 따로라 SecurityContext가 넘어가지 않는다.
 * 만든 회원은 {@link TruncateTables}가 테스트 뒤에 지운다.
 */
@Target({ElementType.METHOD, ElementType.TYPE})
@Retention(RetentionPolicy.RUNTIME)
@WithSecurityContext(factory = WithSceneUserFactory.class)
public @interface WithSceneUser {

    UserStatus status() default UserStatus.ACTIVE;
}
