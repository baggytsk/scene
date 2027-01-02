package scene.auth.google;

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
import scene.auth.SocialLoginException;

/** 구글로 나가는 요청 모양 (구글 OpenID Connect 문서 기준) */
class RestGoogleClientTest {

    private final GoogleLoginProperties properties =
            new GoogleLoginProperties("client-id", "client-secret", "https://api.scene.test/auth/google/callback");
    private MockRestServiceServer server;
    private RestGoogleClient client;

    @BeforeEach
    void setUp() {
        RestClient.Builder builder = RestClient.builder();
        server = MockRestServiceServer.bindTo(builder).build();
        client = new RestGoogleClient(properties, builder.build());
    }

    @Test
    void 이메일과_이름은_요청하지_않고_계정을_고르게_한다() {
        String url = client.authorizeUrl("st", "ch", false);

        assertThat(url).startsWith(RestGoogleClient.AUTHORIZE_URL + "?");
        assertThat(UriComponentsBuilder.fromUriString(url).build().getQueryParams().toSingleValueMap())
                .containsEntry("response_type", "code")
                .containsEntry("client_id", "client-id")
                .containsEntry("scope", "openid")
                .containsEntry("state", "st")
                .containsEntry("code_challenge", "ch")
                .containsEntry("code_challenge_method", "S256")
                .containsEntry("prompt", "select_account");
    }

    @Test
    void 코드를_토큰으로_바꾸고_회원_번호만_읽는다() {
        MultiValueMap<String, String> form = new LinkedMultiValueMap<>();
        form.add("grant_type", "authorization_code");
        form.add("client_id", "client-id");
        form.add("client_secret", "client-secret");
        form.add("redirect_uri", properties.redirectUri());
        form.add("code", "the-code");
        form.add("code_verifier", "the-verifier");
        server.expect(requestTo(RestGoogleClient.TOKEN_URL))
                .andExpect(method(HttpMethod.POST))
                .andExpect(content().formData(form))
                .andRespond(withSuccess("{\"access_token\":\"google-at\",\"id_token\":\"x\"}", MediaType.APPLICATION_JSON));
        server.expect(requestTo(RestGoogleClient.USER_URL))
                .andExpect(method(HttpMethod.GET))
                .andExpect(header("Authorization", "Bearer google-at"))
                .andRespond(withSuccess("{\"sub\":\"110169484474386276334\"}", MediaType.APPLICATION_JSON));

        assertThat(client.fetchUserId("the-code", "the-verifier")).isEqualTo("110169484474386276334");
        server.verify();
    }

    @Test
    void 구글이_거절하거나_번호가_없으면_로그인_실패() {
        server.expect(requestTo(RestGoogleClient.TOKEN_URL)).andRespond(withStatus(HttpStatus.BAD_REQUEST));
        assertThatThrownBy(() -> client.fetchUserId("c", "v")).isInstanceOf(SocialLoginException.class);

        server.reset();
        server.expect(requestTo(RestGoogleClient.TOKEN_URL))
                .andRespond(withSuccess("{\"access_token\":\"at\"}", MediaType.APPLICATION_JSON));
        server.expect(requestTo(RestGoogleClient.USER_URL)).andRespond(withSuccess("{}", MediaType.APPLICATION_JSON));
        assertThatThrownBy(() -> client.fetchUserId("c", "v")).isInstanceOf(SocialLoginException.class);
    }

    @Test
    void 셋_중_하나라도_비면_꺼진_것이다() {
        assertThat(client.configured()).isTrue();
        assertThat(new GoogleLoginProperties("", "s", "r").configured()).isFalse();
        assertThat(new GoogleLoginProperties("i", null, "r").configured()).isFalse();
        assertThat(new GoogleLoginProperties("i", "s", " ").configured()).isFalse();
    }
}
