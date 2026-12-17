package scene.event;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import scene.common.error.ErrorCode;
import scene.common.error.SceneException;
import scene.common.security.SceneAuthentication;
import scene.notification.NotificationTarget;
import scene.notification.NotificationType;
import scene.notification.NotificationWriter;

/**
 * 행사 만들기 · 고치기 (FN-9). 회원이 만들면 검수 대기, 서비스 관리자가 만들면 바로 공개 (FN-51).
 * 고치기는 행사 행을 잠근 뒤 상태에 따라: 검수 대기는 바로 고치고 회차 판을 올림 · 반려는 고치면 다시 검수 ·
 * 공개 행사는 검수 대상 아닌 칸만 바로 (검수 대상 8칸의 수정본은 다음 작업).
 */
@Service
public class EventService {

    /** 행사 길이 상한 (신청자 정보 파기를 미루지 못하게, 진 12/17) */
    static final Duration MAX_LENGTH = Duration.ofDays(7);
    static final int MAX_POSTERS = 10;

    private final EventStore store;
    private final EventQueryService queries;
    private final NotificationWriter notifications;
    private final Clock clock;

    EventService(EventStore store, EventQueryService queries, NotificationWriter notifications, Clock clock) {
        this.store = store;
        this.queries = queries;
        this.notifications = notifications;
        this.clock = clock;
    }

    /** 동아리 명의({@code hostClubId})는 그 동아리 {@code CLUB_MANAGE}가 있을 때만 (트랜잭션 안에서 확인) */
    @Transactional
    public EventDetail create(SceneAuthentication user, @Nullable UUID hostClubId, EventInput input) {
        Instant now = clock.instant();
        check(input, now);
        requireFuture(input.fields(), now);
        Long club = hostClubId == null ? null : store.lockHostClub(hostClubId, user.userId());
        EventStatus status = user.serviceAdmin() ? EventStatus.PUBLISHED : EventStatus.REVIEW;
        EventStore.Created created = store.insert(user.userId(), club, status, input, now);
        store.replaceGenres(created.id(), input.genres());
        if (status == EventStatus.REVIEW) {
            submit(created.id(), user.userId(), now);
        }
        store.replacePosters(created.id(), user.userId(), input.posterIds());
        return queries.detail(created.id(), user);
    }

    /**
     * 통째로 고친다. {@code version}은 상세의 {@code manage.version}: 다른 사람이 먼저 고쳤으면 409 {@code EVENT_STALE}
     * (다른 운영진이 낸 내용을 모르고 덮어쓰지 않게)
     */
    @RequiresEventManager
    @Transactional
    public EventDetail update(UUID eventId, SceneAuthentication user, int version, EventInput input) {
        Instant now = clock.instant();
        EventStore.Locked locked = store.lock(eventId);
        EventStore.Row row = locked.row();
        if (row.status() == EventStatus.CANCELED) {
            throw new SceneException(ErrorCode.EVENT_CANCELED);
        }
        if (!row.fields().endsAt().isAfter(now)) {
            throw new SceneException(ErrorCode.EVENT_ENDED);
        }
        if (row.version() != version) {
            throw new SceneException(ErrorCode.EVENT_STALE);
        }
        check(input, now);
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
            case PUBLISHED -> {
                if (fieldsChanged) {
                    throw invalid("fields", "승인된 행사의 일시 · 장소 · 신청 방식은 아직 바꿀 수 없습니다");
                }
                store.update(row.id(), input, null, EventStatus.PUBLISHED, now);
            }
            case CANCELED -> throw new IllegalStateException();
        }
        store.replaceGenres(row.id(), input.genres());
        store.replacePosters(row.id(), user.userId(), input.posterIds());
        return queries.detail(row.id(), user);
    }

    /** 새 행사 검수 회차 + 서비스 관리자 알림 */
    private void submit(long eventId, long userId, Instant now) {
        long revision = store.insertNewRevision(eventId, userId, now);
        notifications.write(store.serviceAdminsExcept(userId), NotificationType.EVENT_REVIEW_REQUESTED,
                NotificationTarget.eventReview(revision), null, userId, now);
    }

    /** 요청 모양 검사로 못 보는 것: 시각 단위 · 길이 · 신청 방식과 링크 · 장르 · 포스터 중복 */
    private static void check(EventInput in, Instant now) {
        EventFields f = in.fields();
        if (!onMinute(f.startsAt()) || !onMinute(f.endsAt())) {
            throw invalid("startsAt", "시각은 분 단위입니다");
        }
        if (!f.endsAt().isAfter(f.startsAt())) {
            throw invalid("endsAt", "끝은 시작보다 뒤여야 합니다");
        }
        if (Duration.between(f.startsAt(), f.endsAt()).compareTo(MAX_LENGTH) > 0) {
            throw invalid("endsAt", "행사는 7일까지입니다");
        }
        if ((f.applyMethod() == ApplyMethod.EXTERNAL) != (f.externalUrl() != null)) {
            throw invalid("externalUrl", "외부 신청이면 링크가 필요하고, 아니면 넣지 않습니다");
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
