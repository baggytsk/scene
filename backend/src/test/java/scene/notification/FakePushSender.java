package scene.notification;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Function;
import org.springframework.boot.test.context.TestComponent;
import org.springframework.context.annotation.Primary;
import scene.notification.push.PushMessage;
import scene.notification.push.PushResult;
import scene.notification.push.PushSender;

/** 보낸 메시지를 모아 두고, 정해 둔 결과를 돌려준다 (기본: 모두 접수) */
@TestComponent
@Primary
public class FakePushSender implements PushSender {

    public final List<List<PushMessage>> calls = new ArrayList<>();
    private Function<List<PushMessage>, PushResult> answer = FakePushSender::allOk;

    public static PushResult allOk(List<PushMessage> messages) {
        return new PushResult.Accepted(messages.stream().map(m -> PushResult.Ticket.OK).toList());
    }

    public void answer(Function<List<PushMessage>, PushResult> answer) {
        this.answer = answer;
    }

    public void reset() {
        calls.clear();
        answer = FakePushSender::allOk;
    }

    @Override
    public PushResult send(List<PushMessage> messages) {
        calls.add(List.copyOf(messages));
        return answer.apply(messages);
    }
}
