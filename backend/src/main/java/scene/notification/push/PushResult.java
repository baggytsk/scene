package scene.notification.push;

import java.util.List;

/** 한 번 보낸 결과 */
public sealed interface PushResult {

    /** 받았다. 메시지마다 접수표 (보낸 순서대로) */
    record Accepted(List<Ticket> tickets) implements PushResult {
    }

    /** 받지 않은 게 확실하다 (연결 실패 · 5xx · 429). 다시 보내도 두 번 가지 않는다 */
    record NotAccepted(String reason) implements PushResult {
    }

    /** 받았는지 모른다 (응답 제한 초과 · 해석 실패) 또는 요청 자체를 거절했다 (4xx). 다시 보내지 않는다 */
    record Failed(String reason) implements PushResult {
    }

    /** 메시지 하나의 접수표 */
    enum Ticket {
        OK,
        /** 토큰이 더는 그 기기를 가리키지 않는다 → 기기 행을 지운다 */
        DEVICE_NOT_REGISTERED,
        ERROR
    }
}
