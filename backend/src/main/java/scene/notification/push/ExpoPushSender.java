package scene.notification.push;

import java.net.ConnectException;
import java.net.UnknownHostException;
import java.net.http.HttpClient;
import java.net.http.HttpConnectTimeoutException;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.HttpServerErrorException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

/**
 * Expo Push 서비스 (https://docs.expo.dev/push-notifications/sending-notifications/).
 * 접수표만 본다: 영수증에서만 드러나는 오류(키 오류 등)는 로그의 접수표 ID로 손으로 확인한다.
 */
class ExpoPushSender implements PushSender {

    static final String SEND_URL = "https://exp.host/--/api/v2/push/send";
    private static final Logger log = LoggerFactory.getLogger(ExpoPushSender.class);

    private final RestClient rest;

    ExpoPushSender(PushProperties properties) {
        this(properties, RestClient.builder().requestFactory(requestFactory()).build());
    }

    /** 테스트용: MockRestServiceServer에 묶인 RestClient */
    ExpoPushSender(PushProperties properties, RestClient rest) {
        String token = properties.expoAccessToken();
        this.rest = token == null || token.isBlank() ? rest
                : rest.mutate().defaultHeader(HttpHeaders.AUTHORIZATION, "Bearer " + token).build();
    }

    private static JdkClientHttpRequestFactory requestFactory() {
        HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build();
        JdkClientHttpRequestFactory factory = new JdkClientHttpRequestFactory(http);
        factory.setReadTimeout(Duration.ofSeconds(10));
        return factory;
    }

    @Override
    public PushResult send(List<PushMessage> messages) {
        List<Map<String, Object>> body = messages.stream().map(ExpoPushSender::toExpo).toList();
        Map<?, ?> response;
        try {
            response = rest.post()
                    .uri(SEND_URL)
                    .contentType(MediaType.APPLICATION_JSON)
                    .accept(MediaType.APPLICATION_JSON)
                    .body(body)
                    .retrieve()
                    .body(Map.class);
        } catch (HttpServerErrorException e) {
            return new PushResult.NotAccepted("Expo " + e.getStatusCode().value());
        } catch (HttpClientErrorException e) {
            if (e.getStatusCode().value() == 429) {
                return new PushResult.NotAccepted("Expo 429");
            }
            log.warn("Expo가 요청을 거절함: {} {}", e.getStatusCode().value(), e.getResponseBodyAsString());
            return new PushResult.Failed("Expo " + e.getStatusCode().value());
        } catch (RestClientException e) {
            if (notConnected(e)) {
                return new PushResult.NotAccepted("연결 실패");
            }
            // 응답 제한 초과 · 응답 해석 실패: 받았을 수도 있다
            log.warn("Expo 응답을 받지 못함", e);
            return new PushResult.Failed("응답 없음");
        }
        return tickets(response, messages.size());
    }

    private static Map<String, Object> toExpo(PushMessage message) {
        Map<String, Object> expo = new LinkedHashMap<>();
        expo.put("to", message.token());
        expo.put("title", message.title());
        expo.put("body", message.body());
        expo.put("data", message.data());
        expo.put("sound", "default");
        expo.put("channelId", "default");
        return expo;
    }

    private static PushResult tickets(Map<?, ?> response, int size) {
        Object data = response == null ? null : response.get("data");
        if (!(data instanceof List<?> list) || list.size() != size) {
            log.warn("Expo 응답 모양이 다름: {}", response);
            return new PushResult.Failed("응답 모양");
        }
        List<PushResult.Ticket> tickets = new ArrayList<>();
        for (Object item : list) {
            Map<?, ?> ticket = item instanceof Map<?, ?> m ? m : Map.of();
            Object details = ticket.get("details");
            if ("ok".equals(ticket.get("status"))) {
                log.info("푸시 접수: {}", ticket.get("id"));
                tickets.add(PushResult.Ticket.OK);
            } else if (details instanceof Map<?, ?> d && "DeviceNotRegistered".equals(d.get("error"))) {
                tickets.add(PushResult.Ticket.DEVICE_NOT_REGISTERED);
            } else {
                log.warn("푸시 접수 오류: {}", ticket);
                tickets.add(PushResult.Ticket.ERROR);
            }
        }
        return new PushResult.Accepted(tickets);
    }

    /** 요청이 Expo에 닿지 않았다 (연결을 못 맺음) */
    private static boolean notConnected(Throwable e) {
        for (Throwable t = e; t != null; t = t.getCause()) {
            if (t instanceof ConnectException || t instanceof HttpConnectTimeoutException
                    || t instanceof UnknownHostException) {
                return true;
            }
        }
        return false;
    }
}
