package scene.auth.apple;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withServerError;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

import com.nimbusds.jose.crypto.ECDSAVerifier;
import com.nimbusds.jwt.SignedJWT;
import java.net.URI;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.interfaces.ECPublicKey;
import java.security.spec.ECGenParameterSpec;
import java.time.Clock;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.mock.http.client.MockClientHttpRequest;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.test.web.client.ResponseCreator;
import org.springframework.web.client.RestClient;

/** 애플로 나가는 요청 모양 (Sign in with Apple REST API 문서 기준) */
class RestAppleRevocationTest {

    private static final String APP = "kr.co.thescene.app";
    private static final String MINE = "001234.mine.0101";

    private KeyPair pair;
    private MockRestServiceServer server;
    private RestAppleRevocation apple;
    private final List<Map<String, String>> sent = new ArrayList<>();

    @BeforeEach
    void setUp() throws Exception {
        KeyPairGenerator generator = KeyPairGenerator.getInstance("EC");
        generator.initialize(new ECGenParameterSpec("secp256r1"));
        pair = generator.generateKeyPair();
        RestClient.Builder builder = RestClient.builder();
        server = MockRestServiceServer.bindTo(builder).build();
        apple = client(properties(Base64.getEncoder().encodeToString(pair.getPrivate().getEncoded())), builder.build());
    }

    @Test
    void 코드를_토큰으로_바꿔_주인을_확인하고_회수한다() throws Exception {
        exchangeGives(MINE);
        server.expect(requestTo(RestAppleRevocation.REVOKE_URL)).andExpect(this::record).andRespond(withSuccess());

        AppleRevocation.Confirmed confirmed = apple.confirm("the-code");
        assertThat(confirmed.appleUserId()).isEqualTo(MINE);
        assertThat(confirmed.toString()).doesNotContain("refresh-1");
        assertThat(apple.disconnect(confirmed)).isTrue();

        // 코드 교환은 한 번뿐이고, 그때 받은 토큰으로 끊는다
        server.verify();
        assertThat(sent).hasSize(2);
        assertThat(sent.get(0)).containsEntry("grant_type", "authorization_code").containsEntry("code", "the-code")
                .containsEntry("client_id", APP).doesNotContainKey("redirect_uri");
        assertThat(sent.get(1)).containsEntry("token", "refresh-1").containsEntry("token_type_hint", "refresh_token")
                .containsEntry("client_id", APP);
        SignedJWT secret = SignedJWT.parse(sent.get(1).get("client_secret"));
        assertThat(secret.verify(new ECDSAVerifier((ECPublicKey) pair.getPublic()))).isTrue();
        assertThat(secret.getHeader().getKeyID()).isEqualTo("KEY1");
        assertThat(secret.getJWTClaimsSet().getIssuer()).isEqualTo("TEAM1");
        assertThat(secret.getJWTClaimsSet().getSubject()).isEqualTo(APP);
        assertThat(secret.getJWTClaimsSet().getAudience()).containsExactly("https://appleid.apple.com");
    }

    @Test
    void 쓴_코드는_거절이고_우리_키_탓이나_장애는_잠시_뒤로_가른다() {
        tokenAnswers(withStatus(HttpStatus.BAD_REQUEST).body("{\"error\":\"invalid_grant\"}"), false);
        tokenAnswers(withStatus(HttpStatus.BAD_REQUEST).body("{\"error\":\"invalid_client\"}"), true);
        tokenAnswers(withServerError(), true);
        tokenAnswers(withSuccess("{}", MediaType.APPLICATION_JSON), true);
    }

    private void tokenAnswers(ResponseCreator answer, boolean unavailable) {
        server.reset();
        server.expect(requestTo(RestAppleRevocation.TOKEN_URL)).andRespond(answer);
        assertThatThrownBy(() -> apple.confirm("the-code")).isInstanceOfSatisfying(AppleLoginException.class,
                e -> assertThat(e.unavailable()).isEqualTo(unavailable)).hasMessageNotContaining("the-code");
    }

    @Test
    void 연결을_끊지_못하면_거짓을_돌려준다() {
        server.expect(requestTo(RestAppleRevocation.REVOKE_URL)).andRespond(withServerError());
        assertThat(apple.disconnect(new AppleRevocation.Confirmed(MINE, "refresh-1"))).isFalse();
    }

    @Test
    void 키가_없으면_부르지_않고_잘못된_키면_시작할_때_알린다() {
        assertThatThrownBy(() -> client(properties(""), RestClient.create()).confirm("code"))
                .isInstanceOfSatisfying(AppleLoginException.class, e -> assertThat(e.unavailable()).isTrue());
        assertThatThrownBy(() -> client(properties("not-a-key"), RestClient.create()))
                .isInstanceOf(IllegalStateException.class).hasMessageNotContaining("not-a-key");
    }

    private void exchangeGives(String appleUserId) {
        server.expect(requestTo(RestAppleRevocation.TOKEN_URL)).andExpect(this::record).andRespond(withSuccess(
                "{\"access_token\":\"a\",\"refresh_token\":\"refresh-1\",\"id_token\":\"" + appleUserId + "\"}",
                MediaType.APPLICATION_JSON));
    }

    private void record(org.springframework.http.client.ClientHttpRequest request) {
        String body = ((MockClientHttpRequest) request).getBodyAsString();
        sent.add(Arrays.stream(body.split("&")).map(p -> p.split("=", 2))
                .collect(Collectors.toMap(p -> p[0], p -> URLDecoder.decode(p[1], StandardCharsets.UTF_8))));
    }

    private static AppleProperties properties(String key) {
        return new AppleProperties(List.of(APP), "TEAM1", "KEY1", key);
    }

    /** ID 토큰 검증은 {@code AppleLoginApiTest}가 본다. 여기서는 글자 그대로를 애플 사용자 ID로 */
    private static RestAppleRevocation client(AppleProperties properties, RestClient rest) {
        AppleIdentityTokens tokens = new AppleIdentityTokens(properties, Clock.systemUTC(), URI.create("http://127.0.0.1:1")) {
            @Override
            public Identity verify(String identityToken) {
                return new Identity(identityToken, null);
            }
        };
        return new RestAppleRevocation(properties, tokens, Clock.systemUTC(), rest);
    }
}
