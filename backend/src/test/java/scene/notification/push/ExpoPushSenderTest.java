package scene.notification.push;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.header;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.jsonPath;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withException;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

import java.net.ConnectException;
import java.net.SocketTimeoutException;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

/** Expo 응답 → 다시 보낼지 · 끝낼지 · 기기를 지울지 */
class ExpoPushSenderTest {

    private static final List<PushMessage> TWO = List.of(
            new PushMessage("ExponentPushToken[a]", "크루", "가입이 승인됐어요", Map.of("notificationId", "n1")),
            new PushMessage("ExponentPushToken[b]", "크루", "가입이 승인됐어요", Map.of("notificationId", "n1")));

    private MockRestServiceServer server;
    private ExpoPushSender sender;

    @BeforeEach
    void setUp() {
        RestClient.Builder builder = RestClient.builder();
        server = MockRestServiceServer.bindTo(builder).build();
        sender = new ExpoPushSender(new PushProperties(true, "secret"), builder.build());
    }

    @Test
    void 메시지를_묶어_보내고_접수표를_순서대로_읽는다() {
        server.expect(requestTo(ExpoPushSender.SEND_URL))
                .andExpect(method(HttpMethod.POST))
                .andExpect(header("Authorization", "Bearer secret"))
                .andExpect(jsonPath("$[0].to").value("ExponentPushToken[a]"))
                .andExpect(jsonPath("$[0].channelId").value("default"))
                .andExpect(jsonPath("$[1].data.notificationId").value("n1"))
                .andRespond(withSuccess("""
                        {"data":[{"status":"ok","id":"t1"},
                                 {"status":"error","message":"x","details":{"error":"DeviceNotRegistered"}}]}""",
                        MediaType.APPLICATION_JSON));

        assertThat(sender.send(TWO)).isEqualTo(new PushResult.Accepted(
                List.of(PushResult.Ticket.OK, PushResult.Ticket.DEVICE_NOT_REGISTERED)));
        server.verify();
    }

    @Test
    void 다른_접수_오류는_ERROR() {
        server.expect(requestTo(ExpoPushSender.SEND_URL)).andRespond(withSuccess("""
                {"data":[{"status":"error","details":{"error":"MessageRateExceeded"}},{"status":"ok","id":"t"}]}""",
                MediaType.APPLICATION_JSON));

        assertThat(sender.send(TWO)).isEqualTo(new PushResult.Accepted(
                List.of(PushResult.Ticket.ERROR, PushResult.Ticket.OK)));
    }

    @Test
    void 연결_실패_5xx_429는_받지_않은_것() {
        server.expect(requestTo(ExpoPushSender.SEND_URL)).andRespond(withException(new ConnectException("refused")));
        assertThat(sender.send(TWO)).isInstanceOf(PushResult.NotAccepted.class);

        server.reset();
        server.expect(requestTo(ExpoPushSender.SEND_URL)).andRespond(withStatus(HttpStatus.SERVICE_UNAVAILABLE));
        assertThat(sender.send(TWO)).isInstanceOf(PushResult.NotAccepted.class);

        server.reset();
        server.expect(requestTo(ExpoPushSender.SEND_URL)).andRespond(withStatus(HttpStatus.TOO_MANY_REQUESTS));
        assertThat(sender.send(TWO)).isInstanceOf(PushResult.NotAccepted.class);
    }

    @Test
    void 응답_제한_초과_4xx_모양이_다른_응답은_다시_보내지_않는다() {
        server.expect(requestTo(ExpoPushSender.SEND_URL)).andRespond(withException(new SocketTimeoutException()));
        assertThat(sender.send(TWO)).isInstanceOf(PushResult.Failed.class);

        server.reset();
        server.expect(requestTo(ExpoPushSender.SEND_URL)).andRespond(withStatus(HttpStatus.BAD_REQUEST));
        assertThat(sender.send(TWO)).isInstanceOf(PushResult.Failed.class);

        server.reset();
        server.expect(requestTo(ExpoPushSender.SEND_URL))
                .andRespond(withSuccess("{\"data\":[{\"status\":\"ok\"}]}", MediaType.APPLICATION_JSON));
        assertThat(sender.send(TWO)).isInstanceOf(PushResult.Failed.class);
    }
}
