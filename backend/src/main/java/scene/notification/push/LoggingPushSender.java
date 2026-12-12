package scene.notification.push;

import java.util.Collections;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/** Expo를 켜지 않은 환경(local): 보내지 않고 로그만 남기고 받은 것으로 한다 */
class LoggingPushSender implements PushSender {

    private static final Logger log = LoggerFactory.getLogger(LoggingPushSender.class);

    @Override
    public PushResult send(List<PushMessage> messages) {
        for (PushMessage message : messages) {
            log.info("푸시(보내지 않음): {} / {}", message.title(), message.body());
        }
        return new PushResult.Accepted(Collections.nCopies(messages.size(), PushResult.Ticket.OK));
    }
}
