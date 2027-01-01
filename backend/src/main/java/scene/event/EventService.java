package scene.event;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import scene.common.error.ErrorCode;
import scene.common.error.SceneException;
import scene.common.security.SceneAuthentication;
import scene.common.time.SceneTime;
import scene.notification.NotificationTarget;
import scene.notification.NotificationType;
import scene.notification.NotificationWriter;

/**
 * 행사 만들기 · 고치기 (FN-9). 회원이 만들면 검수 대기, 서비스 관리자가 만들면 바로 공개 (FN-51).
 * 고치기는 행사 행을 잠근 뒤 상태에 따라: 검수 대기는 바로 고치고 회차 판을 올림 · 반려는 고치면 다시 검수 ·
 * 공개 행사는 검수 대상 아닌 칸만 바로, 8칸은 수정본 검수.
 */
@Service
public class EventService {

    /** 행사 길이 상한 (신청자 정보 파기를 미루지 못하게, 진 12/17) */
    static final Duration MAX_LENGTH = Duration.ofDays(7);
    static final int MAX_POSTERS = 10;

    private final EventStore store;
    private final EventQueryService queries;
    private final EventApplicationStore applications;
    private final NotificationWriter notifications;
    private final EventCreation creation;
    private final Clock clock;

    EventService(EventStore store, EventQueryService queries, EventApplicationStore applications,
            NotificationWriter notifications, EventCreation creation, Clock clock) {
        this.store = store;
        this.queries = queries;
        this.applications = applications;
        this.notifications = notifications;
        this.creation = creation;
        this.clock = clock;
    }

    /** 동아리 명의({@code hostClubId})는 그 동아리 {@code CLUB_MANAGE}가 있을 때만 (트랜잭션 안에서 확인) */
    @Transactional
    public EventDetail create(SceneAuthentication user, @Nullable UUID hostClubId, EventInput input) {
        creation.require();
        Instant now = clock.instant();
        check(input);
        if (input.source() != null) {
            throw invalid("source", "모은 행사는 일괄 등록으로만 넣습니다");
        }
        requireFuture(input.fields(), now);
        Long club = hostClubId == null ? null : store.lockHostClub(hostClubId, user.userId());
        EventStatus status = user.serviceAdmin() ? EventStatus.PUBLISHED : EventStatus.REVIEW;
        EventStore.Created created = store.insert(user.userId(), club, status, input, now);
        store.replaceGenres(created.id(), input.genres());
        if (status == EventStatus.REVIEW) {
            submit(created.id(), user.userId(), now);
        }
        store.replacePosters(created.id(), user.userId(), input.posterIds(), false);
        return queries.detail(created.id(), user);
    }

    /**
     * 통째로 고친다. {@code version}은 상세의 {@code manage.version}: 다른 사람이 먼저 고쳤으면 409 {@code EVENT_STALE}
     * (다른 운영진이 낸 내용을 모르고 덮어쓰지 않게)
     */
    @RequiresEventManager
    @Transactional
    public EventDetail update(UUID eventId, SceneAuthentication user, int version, EventInput body) {
        Instant now = clock.instant();
        EventStore.Locked locked = store.lock(eventId);
        EventStore.Row row = locked.row();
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
            // 검수 대기 · 반려 고치기는 새로 내는 것과 같다
            creation.require();
        }
        EventInput input = withSource(row, body, now);
        check(input);
        if (!row.collected()) {
            creation.requireSameEvent(locked.content(), input);
        }
        checkApplications(row, input);
        boolean fieldsChanged = !input.fields().equals(row.fields());
        switch (row.status()) {
            case REVIEW -> {
                if (fieldsChanged) {
                    requireFuture(input.fields(), now);
                }
                store.update(row.id(), input, input.fields(), EventStatus.REVIEW, now);
                if (!input.sameAs(locked.content())) {
                    store.bumpPendingRevision(row.id(), user.userId(), now);
                }
            }
            case REJECTED -> {
                // 고치면 다시 낸다: 검수 대기로 들어갈 때마다 지난 일시는 안 된다
                requireFuture(input.fields(), now);
                store.update(row.id(), input, input.fields(), EventStatus.REVIEW, now);
                submit(row.id(), user.userId(), now);
            }
            case PUBLISHED -> updatePublished(row, user, input, fieldsChanged, now);
            case CANCELED -> throw new IllegalStateException();
        }
        store.replaceGenres(row.id(), input.genres());
        store.replacePosters(row.id(), user.userId(), input.posterIds(), row.collected());
        return queries.detail(row.id(), user);
    }

    /**
     * 승인된 행사: 검수 대상 아닌 칸은 바로. 8칸은 공개본과 견줘 다르면 수정본 회차(만들거나 고침), 같으면 대기 수정본을 되돌린다.
     * 서비스 관리자는 검수 없이 바로 반영하고 대기 수정본을 닫는다 (방금 반영한 공개본과 다른 옛 수정본이 나중에 승인되지 않게)
     */
    private void updatePublished(EventStore.Row row, SceneAuthentication user, EventInput input, boolean fieldsChanged,
            Instant now) {
        // 모은 행사는 시각을 모르면 그날 0시로 두므로 당일에도 고칠 수 있게 한다
        if (fieldsChanged && !row.collected()) {
            requireFuture(input.fields(), now);
        }
        if (user.serviceAdmin()) {
            store.update(row.id(), input, input.fields(), EventStatus.PUBLISHED, now);
            store.withdrawPending(row.id(), now);
            notifyChanged(row.id(), row.fields(), input.fields(), applications, notifications, now);
            return;
        }
        store.update(row.id(), input, null, EventStatus.PUBLISHED, now);
        Optional<EventStore.Change> pending = store.pendingChange(row.id());
        if (!fieldsChanged) {
            pending.ifPresent(change -> store.withdrawPending(row.id(), now));
        } else if (pending.isEmpty()) {
            long revision = store.insertChange(row.id(), user.userId(), input.fields(), now);
            notifyAdmins(revision, user.userId(), now);
        } else if (!pending.get().fields().equals(input.fields())) {
            store.updateChange(pending.get().id(), user.userId(), input.fields(), now);
        }
    }

    /** 취소: 공개된, 아직 끝나지 않은 행사만 (FN-9 '다시 열 수 없다'). 대기 수정본은 닫는다 */
    @RequiresEventManager
    @Transactional
    public void cancel(UUID eventId) {
        Instant now = clock.instant();
        EventStore.Row row = store.lock(eventId).row();
        if (row.status() == EventStatus.CANCELED) {
            throw new SceneException(ErrorCode.EVENT_CANCELED);
        }
        if (row.status() != EventStatus.PUBLISHED) {
            throw new SceneException(ErrorCode.EVENT_NOT_PUBLISHED);
        }
        if (row.over(now)) {
            throw new SceneException(ErrorCode.EVENT_ENDED);
        }
        store.cancel(row.id(), now);
        store.withdrawPending(row.id(), now);
        notifications.write(applications.applicants(row.id()), NotificationType.EVENT_CANCELED,
                NotificationTarget.event(row.id()), null, null, now);
    }

    /**
     * 지우기: 어느 상태든. 신청 중인 사람이 있으면 409 {@code EVENT_HAS_APPLICANTS} (서비스 관리자도: 취소하면 신청 기록이
     * '취소됨'으로 남는다). 대기 회차는 닫고 포스터는 지운 사진으로
     */
    @RequiresEventManager
    @Transactional
    public void delete(UUID eventId) {
        Instant now = clock.instant();
        EventStore.Row row = store.lock(eventId).row();
        if (applications.hasApplicants(row.id())) {
            throw new SceneException(ErrorCode.EVENT_HAS_APPLICANTS);
        }
        store.withdrawPending(row.id(), now);
        store.delete(row.id(), now, row.collected());
    }

    /**
     * 모은 행사는 칸을 이어 가고(보내지 않았으면 그대로) 저장한 날을 확인한 날로. 회원 행사를 모은 행사로 바꾸거나
     * 모은 행사를 앱 안 신청으로 바꿀 수는 없다
     */
    private EventInput withSource(EventStore.Row row, EventInput input, Instant now) {
        if (row.source() == null) {
            if (input.source() != null) {
                throw invalid("source", "모은 행사가 아닙니다");
            }
            return input;
        }
        CollectedSource source = input.source() == null ? row.source() : input.source();
        if (source.details() == null) {
            source = source.details(CollectedDetails.kept(row.source(), source));
        }
        if (source.details() != null && (input.source() == null || input.source().details() == null)) {
            source = source.details(source.details().fitting(store.content(row), input));
        }
        return input.collected(source.checkedOn(SceneTime.date(now)));
    }

    /** 새 행사 검수 회차 + 서비스 관리자 알림 */
    private void submit(long eventId, long userId, Instant now) {
        notifyAdmins(store.insertNewRevision(eventId, userId, now), userId, now);
    }

    private void notifyAdmins(long revision, long userId, Instant now) {
        notifications.write(store.serviceAdminsExcept(userId), NotificationType.EVENT_REVIEW_REQUESTED,
                NotificationTarget.eventReview(revision), null, userId, now);
    }

    /**
     * 신청과 맞물린 칸: 유료 종류가 있으면 '유료'를 끌 수 없고, 신청 중인 사람이 있으면 앱 안 신청을 다른 방식으로 바꿀 수 없다
     * (수정본도 낼 수 없고, 승인 때 다시 본다 {@link EventReviewService})
     */
    private void checkApplications(EventStore.Row row, EventInput input) {
        if (row.paid() && !input.paid() && applications.hasPaidTicket(row.id())) {
            throw invalid("paid", "유료 신청 종류가 있어 무료로 바꿀 수 없습니다");
        }
        leavesInApp(row.fields(), input.fields(), row.id(), applications);
    }

    /** 일시 · 장소가 바뀌었으면 신청 중인 사람에게 (바뀔 때마다 하나) */
    static void notifyChanged(long eventId, EventFields before, EventFields after,
            EventApplicationStore applications, NotificationWriter notifications, Instant now) {
        boolean changed = !before.startsAt().equals(after.startsAt()) || !before.endsAt().equals(after.endsAt())
                || before.region() != after.region() || !before.placeName().equals(after.placeName())
                || !before.address().equals(after.address());
        if (changed) {
            notifications.write(applications.applicants(eventId), NotificationType.EVENT_CHANGED,
                    NotificationTarget.event(eventId), null, null, now);
        }
    }

    /** 신청 중인 사람이 있는 앱 안 신청 행사를 다른 신청 방식으로 바꾸려 하면 409 */
    static void leavesInApp(EventFields current, EventFields next, long eventId, EventApplicationStore applications) {
        if (current.applyMethod() == ApplyMethod.IN_APP && next.applyMethod() != ApplyMethod.IN_APP
                && applications.hasApplicants(eventId)) {
            throw new SceneException(ErrorCode.EVENT_HAS_APPLICANTS);
        }
    }

    /** 요청 모양 검사로 못 보는 것: 시각 단위 · 길이 · 신청 방식과 링크 · 장르 · 포스터 중복 */
    static void check(EventInput in) {
        EventFields f = in.fields();
        if (in.source() != null && f.applyMethod() == ApplyMethod.IN_APP) {
            throw invalid("applyMethod", "모은 행사는 앱 안에서 신청받지 않습니다");
        }
        if (in.kinds().isEmpty()) {
            throw invalid("kinds", "형태를 하나 이상 골라야 합니다");
        }
        if (!onMinute(f.startsAt()) || !onMinute(f.endsAt())) {
            throw invalid("startsAt", "시각은 분 단위입니다");
        }
        if (!f.endsAt().isAfter(f.startsAt())) {
            throw invalid("endsAt", "끝은 시작보다 뒤여야 합니다");
        }
        if (Duration.between(f.startsAt(), f.endsAt()).compareTo(MAX_LENGTH) > 0) {
            throw invalid("endsAt", "행사는 7일까지입니다");
        }
        WeeklyClass weekly = in.weekly();
        if (weekly != null) {
            if (in.kinds().stream().noneMatch(k -> k == EventKind.CLASS || k == EventKind.WORKSHOP)) {
                throw invalid("weekly", "매주 반복은 클래스와 워크샵만 됩니다");
            }
            if (Duration.between(f.startsAt(), f.endsAt()).compareTo(Duration.ofDays(1)) > 0) {
                throw invalid("endsAt", "매주 하는 수업은 하루 안에 끝나야 합니다");
            }
            LocalDate first = SceneTime.date(f.startsAt());
            if (!weekly.days().contains(first.getDayOfWeek())) {
                throw invalid("weekly", "첫 수업 날의 요일이 들어 있어야 합니다");
            }
            if (weekly.until() != null && (weekly.until().isBefore(first) || weekly.until().isAfter(first.plusYears(1)))) {
                throw invalid("weekly", "마지막 수업일은 첫 수업부터 1년 안이어야 합니다");
            }
        }
        if ((f.applyMethod() == ApplyMethod.EXTERNAL) != (f.externalUrl() != null)) {
            throw invalid("externalUrl", "외부 신청이면 링크가 필요하고, 아니면 넣지 않습니다");
        }
        Instant closesAt = in.externalClosesAt();
        if (closesAt != null) {
            if (f.applyMethod() != ApplyMethod.EXTERNAL) {
                throw invalid("externalClosesAt", "외부 신청일 때만 넣습니다");
            }
            if (!onMinute(closesAt)) {
                throw invalid("externalClosesAt", "시각은 분 단위입니다");
            }
            if (closesAt.isAfter(in.lastEndsAt())) {
                throw invalid("externalClosesAt", "신청 마감은 행사가 끝나기 전이어야 합니다");
            }
        }
        if (f.applyMethod() == ApplyMethod.ONSITE && f.onsiteAlso()) {
            throw invalid("onsiteAlso", "현장 접수만인 행사입니다");
        }
        if (new HashSet<>(in.genres()).size() != in.genres().size()) {
            throw invalid("genres", "같은 장르가 두 번 있습니다");
        }
        if (in.posterIds().size() > MAX_POSTERS || new HashSet<>(in.posterIds()).size() != in.posterIds().size()) {
            throw invalid("posterIds", "포스터는 서로 다른 사진 10장까지입니다");
        }
    }

    /** 지난 일시로는 등록 · 다시 내기 · 일시 변경을 할 수 없다 (FN-9) */
    private static void requireFuture(EventFields fields, Instant now) {
        if (!fields.startsAt().isAfter(now)) {
            throw invalid("startsAt", "지난 일시로는 등록할 수 없습니다");
        }
    }

    private static boolean onMinute(Instant at) {
        return at.getEpochSecond() % 60 == 0 && at.getNano() == 0;
    }

    static SceneException invalid(String field, String reason) {
        return new SceneException(ErrorCode.VALIDATION_FAILED,
                Map.of("errors", List.of(Map.of("field", field, "reason", reason))));
    }
}
