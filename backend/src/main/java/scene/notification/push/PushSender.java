package scene.notification.push;

import java.util.List;

/** 푸시를 보내는 곳. 운영은 Expo Push 서비스, 테스트는 가짜 */
public interface PushSender {

    /** 한 번에 보낼 수 있는 메시지 수 (Expo 한도) */
    int MAX_MESSAGES = 100;

    /** @param messages {@link #MAX_MESSAGES}개 이하 */
    PushResult send(List<PushMessage> messages);
}
