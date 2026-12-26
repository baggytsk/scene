package scene.event;

import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import scene.common.error.ErrorCode;
import scene.common.error.SceneException;
import scene.common.security.SceneAuthentication;

/**
 * 신청 양식 저장 · 조회 (FN-10 · FN-49). 저장은 행사 행 {@code FOR UPDATE} 안에서 통째로 바꾼다:
 * 신청 · 본인 취소가 행사 행 {@code FOR SHARE}를 먼저 잡으므로 그사이 신청 중 수가 바뀌지 않는다.
 */
@Service
public class EventApplicationFormService {

    static final int MAX_TICKETS = 20;
    static final int MAX_QUESTIONS = 30;
    static final int MAX_OPTIONS = 20;

    private final EventStore events;
    private final EventApplicationStore store;
    private final EventAccess access;
    private final EventCreation creation;
    private final Clock clock;

    EventApplicationFormService(EventStore events, EventApplicationStore store, EventAccess access,
            EventCreation creation, Clock clock) {
        this.events = events;
        this.store = store;
        this.access = access;
        this.creation = creation;
        this.clock = clock;
    }

    /** 저장 요청 (글자는 컨트롤러가 정리 · 길이 검사) */
    record FormInput(@Nullable Instant closesAt, boolean collectContact, boolean collectAffiliation,
            List<TicketInput> tickets, List<QuestionInput> questions, ApplicationForm.@Nullable BankAccount account) {
    }

    /** {@code ticketId}가 없으면 새 종류 */
    record TicketInput(@Nullable UUID ticketId, String name, int price, @Nullable Integer capacity) {
    }

    /** {@code questionId}가 없으면 새 질문 */
    record QuestionInput(@Nullable UUID questionId, String label, ApplicationForm.QuestionKind kind,
            List<String> options, boolean required) {
    }

    /**
     * 통째로 저장하고 행사 편집 판을 올린다. {@code version}은 행사 상세의 {@code manage.version}.
     * 신청 중인 사람이 있으면 종류 더하기 · 이름 · 정원 · 순서 · 마감 · 계좌만 바꿀 수 있다
     */
    @RequiresEventManager
    @Transactional
    public ApplicationView.ApplicationFormView save(UUID eventId, SceneAuthentication user, int version, FormInput input) {
        Instant now = clock.instant();
        EventStore.Row row = events.lock(eventId).row();
        if (row.status() == EventStatus.CANCELED) {
            throw new SceneException(ErrorCode.EVENT_CANCELED);
        }
        if (row.over(now)) {
            throw new SceneException(ErrorCode.EVENT_ENDED);
        }
        if (row.version() != version) {
            throw new SceneException(ErrorCode.EVENT_STALE);
        }
        if (row.status() != EventStatus.PUBLISHED && !row.collected()) {
            creation.require();
        }
        check(input, row);
        Optional<ApplicationForm> current = store.form(row.id());
        List<ApplicationForm.Ticket> tickets = store.tickets(row.id());
        Map<UUID, ApplicationForm.Ticket> byId = new HashMap<>();
        tickets.forEach(t -> byId.put(t.publicId(), t));
        List<ApplicationForm.Question> questions = questions(input.questions(),
                current.map(ApplicationForm::questions).orElse(List.of()));
        if (!row.collected()) {
            creation.requireSameForm(current, tickets, input, questions);
        }
        boolean applicants = store.hasApplicants(row.id());

        Set<UUID> kept = new HashSet<>();
        for (TicketInput t : input.tickets()) {
            if (t.ticketId() == null) {
                continue;
            }
            ApplicationForm.Ticket old = byId.get(t.ticketId());
            if (old == null || !kept.add(t.ticketId())) {
                throw EventService.invalid("tickets", "이 행사에 없는 종류이거나 두 번 있습니다");
            }
            if (t.capacity() != null && t.capacity() < old.appliedCount()) {
                throw EventService.invalid("tickets", "정원은 신청 중인 수보다 적을 수 없습니다");
            }
            if (applicants && t.price() != old.price()) {
                throw new SceneException(ErrorCode.FORM_LOCKED);
            }
        }
        if (applicants) {
            boolean removesApplied = tickets.stream()
                    .anyMatch(t -> !kept.contains(t.publicId()) && t.appliedCount() > 0);
            ApplicationForm before = current.orElse(null);
            boolean changed = before == null || !before.questions().equals(questions)
                    || before.collectContact() != input.collectContact()
                    || before.collectAffiliation() != input.collectAffiliation();
            if (removesApplied || changed) {
                throw new SceneException(ErrorCode.FORM_LOCKED);
            }
        }
        ApplicationForm.BankAccount oldAccount = current.map(ApplicationForm::account).orElse(null);
        boolean accountChanged = !Objects.equals(oldAccount, input.account());
        if (accountChanged && oldAccount != null && row.status() == EventStatus.PUBLISHED && !user.serviceAdmin()) {
            // 공개 뒤 입금 계좌 바꾸기는 사기 경로라 서비스 관리자만 (처음 넣기는 된다)
            throw new SceneException(ErrorCode.ACCOUNT_LOCKED);
        }

        store.saveForm(row.id(), new ApplicationForm(input.closesAt(), input.collectContact(),
                input.collectAffiliation(), questions, input.account()), now);
        for (ApplicationForm.Ticket t : tickets) {
            if (!kept.contains(t.publicId())) {
                store.removeTicket(t.id(), now);
            }
        }
        for (int i = 0; i < input.tickets().size(); i++) {
            TicketInput t = input.tickets().get(i);
            if (t.ticketId() == null) {
                store.insertTicket(row.id(), i, t.name(), t.price(), t.capacity(), now);
            } else {
                store.updateTicket(byId.get(t.ticketId()).id(), i, t.name(), t.price(), t.capacity());
            }
        }
        events.touch(row.id(), now);
        if (accountChanged && row.status() == EventStatus.REVIEW) {
            // 서비스 관리자가 본 판의 계좌만 승인되게
            events.bumpPendingRevision(row.id(), user.userId(), now);
        }
        return view(row.id(), true, true);
    }

    /** 로그인 회원: 공개 · 취소 행사. 행사 관리자 · 서비스 관리자는 검수 중 행사도 */
    @NoEventManager("공개 행사는 로그인 회원 누구나, 검수 중이면 서비스가 관리자만 보인다")
    @Transactional(readOnly = true)
    public ApplicationView.ApplicationFormView form(UUID eventId, SceneAuthentication user) {
        EventStore.Row row = events.find(eventId);
        boolean manager = access.manages(row.id(), user.userId());
        boolean open = row.status() == EventStatus.PUBLISHED || row.status() == EventStatus.CANCELED;
        if (!open && !manager && !user.serviceAdmin()) {
            throw new SceneException(ErrorCode.EVENT_NOT_FOUND);
        }
        // 서비스 관리자는 검수 때 계좌와 정원을 함께 본다
        return view(row.id(), manager, manager || user.serviceAdmin());
    }

    private ApplicationView.ApplicationFormView view(long eventId, boolean manager, boolean showAccount) {
        ApplicationForm form = store.form(eventId)
                .orElse(new ApplicationForm(null, false, false, List.of(), null));
        List<ApplicationForm.Ticket> tickets = store.tickets(eventId);
        boolean paid = tickets.stream().anyMatch(t -> t.price() > 0);
        ApplicationView.ApplicationFormManage manage = null;
        if (manager) {
            EventStore.Row row = events.find(eventId);
            manage = new ApplicationView.ApplicationFormManage(row.version(), store.hasApplicants(eventId));
        }
        return new ApplicationView.ApplicationFormView(form.closesAt(), form.collectContact(), form.collectAffiliation(),
                tickets.stream().map(t -> ticket(t, manager || showAccount)).toList(), form.questions(),
                paid || showAccount ? form.account() : null, EventApplicationStore.CONSENT_VERSION, manage);
    }

    static ApplicationView.ApplicationTicket ticket(ApplicationForm.Ticket t, boolean manager) {
        return new ApplicationView.ApplicationTicket(t.publicId(), t.name(), t.price(),
                manager ? t.capacity() : null, manager ? t.remaining() : null, manager ? t.appliedCount() : null, t.full());
    }

    /** 요청 모양 검사로 못 보는 것: 마감 · 유료 조건 · 개수 · 객관식 보기 */
    private static void check(FormInput in, EventStore.Row row) {
        if (in.closesAt() != null) {
            if (in.closesAt().getEpochSecond() % 60 != 0 || in.closesAt().getNano() != 0) {
                throw EventService.invalid("closesAt", "시각은 분 단위입니다");
            }
            if (in.closesAt().isAfter(row.applyUntil())) {
                throw EventService.invalid("closesAt", "신청 마감은 행사 시작 전이어야 합니다");
            }
        }
        if (in.tickets().size() > MAX_TICKETS) {
            throw EventService.invalid("tickets", "신청 종류는 20개까지입니다");
        }
        if (in.tickets().stream().anyMatch(t -> t.price() > 0)) {
            if (!row.paid()) {
                throw EventService.invalid("tickets", "유료 종류는 유료 행사에만 둘 수 있습니다");
            }
            if (in.account() == null) {
                throw EventService.invalid("bankAccount", "유료 종류가 있으면 입금 계좌가 필요합니다");
            }
        }
        if (in.questions().size() > MAX_QUESTIONS) {
            throw EventService.invalid("questions", "질문은 30개까지입니다");
        }
        for (QuestionInput q : in.questions()) {
            boolean choice = q.kind() == ApplicationForm.QuestionKind.CHOICE;
            if (choice ? q.options().isEmpty() || q.options().size() > MAX_OPTIONS : !q.options().isEmpty()) {
                throw EventService.invalid("questions", "객관식은 보기 1~20개, 단답은 보기 없이");
            }
            if (new HashSet<>(q.options()).size() != q.options().size()) {
                throw EventService.invalid("questions", "같은 보기가 두 번 있습니다");
            }
        }
    }

    /** 새 질문에 ID를 붙인다. 보낸 {@code questionId}는 지금 양식에 있는 것만 (두 번 쓰지 않게) */
    private static List<ApplicationForm.Question> questions(List<QuestionInput> inputs,
            List<ApplicationForm.Question> current) {
        Set<UUID> known = new HashSet<>();
        current.forEach(q -> known.add(q.questionId()));
        Set<UUID> seen = new HashSet<>();
        List<ApplicationForm.Question> result = new ArrayList<>();
        for (QuestionInput q : inputs) {
            UUID id = q.questionId();
            if (id == null) {
                id = UUID.randomUUID();
            } else if (!known.contains(id) || !seen.add(id)) {
                throw EventService.invalid("questions", "이 양식에 없는 질문이거나 두 번 있습니다");
            }
            result.add(new ApplicationForm.Question(id, q.label(), q.kind(), List.copyOf(q.options()), q.required()));
        }
        return result;
    }
}
