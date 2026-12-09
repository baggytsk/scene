package scene.auth.kakao;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.content;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.header;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.util.MultiValueMap;
import org.springframework.web.client.RestClient;
import org.springframework.web.util.UriComponentsBuilder;

/** 카카오로 나가는 요청 모양 (카카오 REST API 문서 기준) */
class RestKakaoClientTest {

    private final KakaoProperties properties =
            new KakaoProperties("client-id", "client-secret", "https://api.scene.test/auth/kakao/callback");
    private MockRestServiceServer server;
    private RestKakaoClient client;

    @BeforeEach
    void setUp() {
        RestClient.Builder builder = RestClient.builder();
        server = MockRestServiceServer.bindTo(builder).build();
        client = new RestKakaoClient(properties, builder.build());
    }

    @Test
    void 인가_주소에_state와_S256_challenge를_싣는다() {
        var params = UriComponentsBuilder.fromUriString(client.authorizeUrl("st", "ch")).build().getQueryParams();

        assertThat(client.authorizeUrl("st", "ch")).startsWith(RestKakaoClient.AUTHORIZE_URL + "?");
        assertThat(params.toSingleValueMap()).containsEntry("response_type", "code")
                .containsEntry("client_id", "client-id")
                .containsEntry("state", "st")
                .containsEntry("code_challenge", "ch")
                .containsEntry("code_challenge_method", "S256")
                .doesNotContainKey("scope");
    }

    @Test
    void 코드를_토큰으로_바꾸고_회원번호만_읽는다() {
        MultiValueMap<String, String> form = new LinkedMultiValueMap<>();
        form.add("grant_type", "authorization_code");
        form.add("client_id", "client-id");
        form.add("client_secret", "client-secret");
        form.add("redirect_uri", properties.redirectUri());
        form.add("code", "the-code");
        form.add("code_verifier", "the-verifier");
        server.expect(requestTo(RestKakaoClient.TOKEN_URL))
                .andExpect(method(HttpMethod.POST))
                .andExpect(content().formData(form))
                .andRespond(withSuccess("{\"access_token\":\"kakao-at\",\"token_type\":\"bearer\"}",
                        MediaType.APPLICATION_JSON));
        server.expect(requestTo(RestKakaoClient.USER_URL))
                .andExpect(method(HttpMethod.GET))
                .andExpect(header("Authorization", "Bearer kakao-at"))
                .andRespond(withSuccess("{\"id\":4242424242,\"connected_at\":\"2026-12-09T00:00:00Z\"}",
                        MediaType.APPLICATION_JSON));

        assertThat(client.fetchUserId("the-code", "the-verifier")).isEqualTo("4242424242");
        server.verify();
    }

    @Test
    void 카카오가_거절하면_KakaoLoginException() {
        server.expect(requestTo(RestKakaoClient.TOKEN_URL))
                .andRespond(withStatus(HttpStatus.BAD_REQUEST).contentType(MediaType.APPLICATION_JSON)
                        .body("{\"error\":\"invalid_grant\"}"));

        assertThatThrownBy(() -> client.fetchUserId("bad", "v")).isInstanceOf(KakaoLoginException.class)
                .hasMessageNotContaining("bad");
    }

    @Test
    void 응답에_id가_없으면_KakaoLoginException() {
        server.expect(requestTo(RestKakaoClient.TOKEN_URL))
                .andRespond(withSuccess("{\"access_token\":\"kakao-at\"}", MediaType.APPLICATION_JSON));
        server.expect(requestTo(RestKakaoClient.USER_URL))
                .andRespond(withSuccess("{}", MediaType.APPLICATION_JSON));

        assertThatThrownBy(() -> client.fetchUserId("c", "v")).isInstanceOf(KakaoLoginException.class);
    }
}
