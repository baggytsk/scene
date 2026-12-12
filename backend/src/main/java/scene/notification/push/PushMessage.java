package scene.notification.push;

import java.util.Map;

/** 기기 하나로 보낼 푸시 하나. data는 앱이 누를 때 읽는다 (알림 ID · 갈 곳) */
public record PushMessage(String token, String title, String body, Map<String, Object> data) {
}
