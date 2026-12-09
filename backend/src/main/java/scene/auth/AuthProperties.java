package scene.auth;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * 토큰 서명 설정.
 *
 * @param tokenSecret Access 토큰 HS256 키 (Base64, 32바이트 이상). 운영은 환경 변수로만 넣는다
 * @param generateDevSecret 키가 비어 있으면 시작할 때마다 무작위 키를 만든다. local 프로필 전용 (재시작하면 로그인이 풀린다)
 */
@ConfigurationProperties("scene.auth")
public record AuthProperties(String tokenSecret, boolean generateDevSecret) {
}
