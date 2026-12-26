package scene.event;

import java.util.List;
import java.util.Objects;
import java.util.Optional;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import scene.common.error.ErrorCode;
import scene.common.error.SceneException;

/**
 * 회원의 행사 만들기를 켜고 끄는 설정 하나 ({@code scene.event.creation}, 처음 값은 꺼짐). 서비스 관리자도 예외가 없고
 * 모은 행사(시트 · 일괄 등록)는 해당하지 않는다. 꺼 두면 새 행사로 바꿔 쓰는 길(다시 내기 · 내용 바꾸기 · 새 행사 승인)도 막는다.
 */
@Component
class EventCreation {

    private static final Logger log = LoggerFactory.getLogger(EventCreation.class);

    private final boolean on;

    EventCreation(@Value("${scene.event.creation:}") String value) {
        this.on = read(value);
        log.info("행사 만들기: {}", on ? "켜짐" : "꺼짐");
    }

    /** 모르는 값이면 서버는 뜨고 꺼짐으로 본다 */
    static boolean read(String value) {
        String v = value.trim();
        if (!v.isEmpty() && !v.equals("on") && !v.equals("off")) {
            log.error("행사 만들기 설정이 이상해 꺼 둔다: {} (on이나 off)", v);
        }
        return v.equals("on");
    }

    boolean on() {
        return on;
    }

    void require() {
        if (!on()) {
            throw new SceneException(ErrorCode.EVENT_CREATION_OFF);
        }
    }

    /** 공개된 행사는 검수받는 8칸과 외부 신청 마감만 바꿀 수 있다. 나머지가 바뀌면 다른 행사가 될 수 있다 */
    void requireSameEvent(EventInput before, EventInput after) {
        if (!on() && !after.with(before.fields(), before.externalClosesAt()).sameAs(before)) {
            throw new SceneException(ErrorCode.EVENT_CREATION_OFF);
        }
    }

    /** 공개된 행사의 신청 양식은 정원과 마감만. 입금 계좌는 양식의 원래 규칙을 따른다 */
    void requireSameForm(Optional<ApplicationForm> before, List<ApplicationForm.Ticket> tickets,
            EventApplicationFormService.FormInput after, List<ApplicationForm.Question> questions) {
        if (on()) {
            return;
        }
        boolean sameTickets = tickets.size() == after.tickets().size();
        for (int i = 0; sameTickets && i < tickets.size(); i++) {
            ApplicationForm.Ticket old = tickets.get(i);
            EventApplicationFormService.TicketInput t = after.tickets().get(i);
            sameTickets = Objects.equals(t.ticketId(), old.publicId()) && t.name().equals(old.name())
                    && t.price() == old.price();
        }
        if (!sameTickets || !before.map(ApplicationForm::questions).orElse(List.of()).equals(questions)
                || before.map(ApplicationForm::collectContact).orElse(false) != after.collectContact()
                || before.map(ApplicationForm::collectAffiliation).orElse(false) != after.collectAffiliation()) {
            throw new SceneException(ErrorCode.EVENT_CREATION_OFF);
        }
    }
}
