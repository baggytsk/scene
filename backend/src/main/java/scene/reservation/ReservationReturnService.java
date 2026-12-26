package scene.reservation;

import java.sql.Timestamp;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.IntStream;
import org.jspecify.annotations.Nullable;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import scene.club.ClubPermission;
import scene.club.RequiresClubMember;
import scene.club.RequiresClubPermission;
import scene.common.error.ErrorCode;
import scene.common.error.SceneException;
import scene.photo.PhotoKeys;
import scene.photo.PhotoPurpose;
import scene.photo.PhotoService;
import scene.photo.PhotoUrls;

/**
 * 연습 공간 사용 후 기록 (FN-3). 켜 둔 공간의 확정 예약이 끝난 뒤 24시간 안에 담당자가 남기고, 예약 승인 권한자가 확인한다.
 * 선택이라 남기지 않아도 다른 예약을 막지 않는다. 동아리 사진 가운데 이것만 부원 전체가 아니라
 * 담당자 본인 · 예약 승인 권한자에게만 주소를 준다.
 */
@Service
public class ReservationReturnService {

    /** 끝난 뒤 남기고 고칠 수 있는 시간 */
    static final Duration WRITE_WINDOW = Duration.ofHours(24);
    /** 끝난 뒤 보관 기간. 읽을 때도 같은 기준으로 거르고, 일괄 처리가 지운다 */
    static final Duration KEEP = Duration.ofDays(90);
    /** 목록에 보이는 지난 예약. 확인 전 기록은 이보다 오래돼도 보인다 */
    static final Duration LIST_WINDOW = Duration.ofDays(7);
    static final int MAX_LIST = 200;

    private final ReservationStore store;
    private final PhotoService photos;
    private final PhotoUrls photoUrls;
    private final JdbcClient jdbc;
    private final Clock clock;

    ReservationReturnService(ReservationStore store, PhotoService photos, PhotoUrls photoUrls, JdbcClient jdbc,
            Clock clock) {
        this.store = store;
        this.photos = photos;
        this.photoUrls = photoUrls;
        this.jdbc = jdbc;
        this.clock = clock;
    }

    /** 응답에 싣는 두 값 */
    record ForViewer(@Nullable ReturnRecord record, boolean writable) {
    }

    /** 남기기 · 고치기 (통째로). 담당자만, 확인되기 전까지. 메시지 · 사진 중 하나는 있어야 한다 */
    @RequiresClubMember
    @Transactional
    public ReturnRecord write(UUID clubId, long userId, UUID reservationId, @Nullable String message,
            List<UUID> photoIds) {
        if (message == null && photoIds.isEmpty()) {
            throw new SceneException(ErrorCode.VALIDATION_FAILED);
        }
        ReservationStore.ClubRow club = store.lockClub(clubId);
        ReservationStore.Row target = store.lockReservation(club, reservationId);
        if (target.view().kind() != ReservationKind.RESERVATION || target.resourceKind() != ResourceKind.SPACE) {
            throw new SceneException(ErrorCode.RESERVATION_NOT_FOUND);
        }
        if (target.ownerUserIdOrZero() != userId) {
            throw new SceneException(ErrorCode.FORBIDDEN);
        }
        Instant now = clock.instant();
        if (target.view().status() != ReservationStatus.CONFIRMED || !enabled(target.id())) {
            throw new SceneException(ErrorCode.RESERVATION_STATE_CHANGED);
        }
        if (!inWindow(target.view().endsAt(), now)) {
            throw new SceneException(ErrorCode.RETURN_CLOSED);
        }
        // 확인된 기록이면 0행. 예약 행을 잠갔으므로 확인과 겹치지 않는다
        int saved = jdbc.sql("""
                        INSERT INTO reservation_returns (club_id, reservation_id, message, created_at, updated_at)
                        VALUES (:club, :reservation, :message, :now, :now)
                        ON CONFLICT (reservation_id) DO UPDATE SET message = EXCLUDED.message, updated_at = EXCLUDED.updated_at
                        WHERE reservation_returns.confirmed_at IS NULL
                        """)
                .param("club", club.id())
                .param("reservation", target.id())
                .param("message", message)
                .param("now", Timestamp.from(now))
                .update();
        if (saved == 0) {
            throw new SceneException(ErrorCode.RETURN_CONFIRMED);
        }
        replacePhotos(club.id(), target.id(), userId, photoIds);
        return find(target.id(), target.view().endsAt(), now);
    }

    /** 확인. 이미 확인했으면 그대로 (처음 확인한 사람 · 시각을 남긴다) */
    @RequiresClubPermission(ClubPermission.RESERVATION_APPROVE)
    @Transactional
    public ReturnRecord confirm(UUID clubId, long userId, UUID reservationId) {
        ReservationStore.ClubRow club = store.lockClub(clubId, userId, ClubPermission.RESERVATION_APPROVE);
        ReservationStore.Row target = store.lockReservation(club, reservationId);
        Instant now = clock.instant();
        jdbc.sql("""
                        UPDATE reservation_returns SET confirmed_by_user_id = :user, confirmed_at = :now, updated_at = :now
                        WHERE reservation_id = :reservation AND confirmed_at IS NULL
                        """)
                .param("user", userId)
                .param("now", Timestamp.from(now))
                .param("reservation", target.id())
                .update();
        ReturnRecord record = find(target.id(), target.view().endsAt(), now);
        if (record == null) {
            throw new SceneException(ErrorCode.RETURN_NOT_FOUND);
        }
        return record;
    }

    /** 켜 둔 공간의 최근 7일에 끝난 예약(기록 없음 포함) + 그보다 오래된 확인 전 기록 */
    @RequiresClubPermission(ClubPermission.RESERVATION_APPROVE)
    @Transactional(readOnly = true)
    public ReturnList list(UUID clubId, long userId) {
        Instant now = clock.instant();
        record Item(ReservationStore.Row row, String resourceName, ReturnList.ReturnState state) {
        }
        List<Item> items = jdbc.sql("""
                        SELECT v.*, x.resource_name, x.return_state
                        FROM (%s) v
                        JOIN (SELECT r.id, s.name AS resource_name,
                                     CASE WHEN rt.reservation_id IS NULL THEN 'MISSING'
                                          WHEN rt.confirmed_at IS NULL THEN 'WRITTEN' ELSE 'CONFIRMED' END AS return_state
                              FROM reservations r
                              JOIN resources s ON s.id = r.resource_id
                              LEFT JOIN reservation_returns rt ON rt.reservation_id = r.id
                              WHERE r.club_id = (SELECT id FROM clubs WHERE public_id = :club AND deleted_at IS NULL)
                                AND r.kind = 'RESERVATION' AND r.status = 'CONFIRMED' AND r.ends_at <= :now
                                AND ((r.ends_at > :recent AND (rt.reservation_id IS NOT NULL OR s.return_record_enabled))
                                     OR (r.ends_at > :keep AND rt.reservation_id IS NOT NULL AND rt.confirmed_at IS NULL))
                             ) x ON x.id = v.id
                        ORDER BY v.ends_at DESC, v.id DESC
                        LIMIT :limit
                        """.formatted(ReservationStore.VIEW_SELECT))
                .param("club", clubId)
                .param("now", Timestamp.from(now))
                .param("recent", Timestamp.from(now.minus(LIST_WINDOW)))
                .param("keep", Timestamp.from(now.minus(KEEP)))
                .param("limit", MAX_LIST)
                .query((rs, n) -> new Item(ReservationStore.row(rs, userId), rs.getString("resource_name"),
                        ReturnList.ReturnState.valueOf(rs.getString("return_state"))))
                .list();
        List<ReservationView> views = store.views(items.stream().map(Item::row).toList());
        return new ReturnList(IntStream.range(0, items.size())
                .mapToObj(i -> new ReturnList.ReturnItem(views.get(i), items.get(i).resourceName(),
                        items.get(i).state()))
                .toList());
    }

    /**
     * 예약 상세에 실을 기록. 보는 사람이 담당자 본인 · 예약 승인 권한자가 아니면 비운다.
     * 부르는 쪽이 활동 부원인지 확인했다
     */
    @Transactional(propagation = Propagation.MANDATORY)
    ForViewer forViewer(ReservationStore.ClubRow club, ReservationStore.Row row, long viewerId) {
        ReservationView view = row.view();
        boolean owner = row.ownerUserIdOrZero() == viewerId;
        if (view.kind() != ReservationKind.RESERVATION || (!owner && !store.canApprove(club, viewerId))) {
            return new ForViewer(null, false);
        }
        Instant now = clock.instant();
        ReturnRecord record = find(row.id(), view.endsAt(), now);
        boolean writable = owner && view.status() == ReservationStatus.CONFIRMED && inWindow(view.endsAt(), now)
                && (record == null || record.confirmedAt() == null) && enabled(row.id());
        return new ForViewer(record, writable);
    }

    /** 보관 기간이 지난 기록을 지우고 사진은 지운 표시. 한 묶음 처리한 수 */
    @Transactional
    int deleteExpired(int limit) {
        List<Long> ids = jdbc.sql("""
                        SELECT rt.reservation_id FROM reservation_returns rt JOIN reservations r ON r.id = rt.reservation_id
                        WHERE r.ends_at <= :cutoff ORDER BY rt.reservation_id LIMIT :limit
                        """)
                .param("cutoff", Timestamp.from(clock.instant().minus(KEEP)))
                .param("limit", limit)
                .query(Long.class)
                .list();
        if (ids.isEmpty()) {
            return 0;
        }
        photos.discardReturnPhotos(ids);
        jdbc.sql("DELETE FROM reservation_return_photos WHERE reservation_id IN (:ids)").param("ids", ids).update();
        return jdbc.sql("DELETE FROM reservation_returns WHERE reservation_id IN (:ids)").param("ids", ids).update();
    }

    private static boolean inWindow(Instant endsAt, Instant now) {
        return !now.isBefore(endsAt) && now.isBefore(endsAt.plus(WRITE_WINDOW));
    }

    private boolean enabled(long reservationId) {
        return jdbc.sql("""
                        SELECT s.return_record_enabled FROM reservations r JOIN resources s ON s.id = r.resource_id
                        WHERE r.id = :id
                        """)
                .param("id", reservationId)
                .query(Boolean.class)
                .single();
    }

    private @Nullable ReturnRecord find(long reservationId, Instant endsAt, Instant now) {
        if (!endsAt.plus(KEEP).isAfter(now)) {
            return null;
        }
        return jdbc.sql("""
                        SELECT message, created_at, confirmed_at FROM reservation_returns WHERE reservation_id = :id
                        """)
                .param("id", reservationId)
                .query((rs, n) -> {
                    Timestamp confirmed = rs.getTimestamp("confirmed_at");
                    return new ReturnRecord(rs.getString("message"),
                            attached(reservationId).keySet().stream()
                                    .map(id -> new ReturnRecord.ReturnPhoto(id,
                                            photoUrls.internal(id, PhotoKeys.Variant.DISPLAY),
                                            photoUrls.internal(id, PhotoKeys.Variant.THUMB)))
                                    .toList(),
                            rs.getTimestamp("created_at").toInstant(),
                            confirmed == null ? null : confirmed.toInstant());
                })
                .optional()
                .orElse(null);
    }

    /** 붙은 사진 (공개 ID → 내부 ID), 올린 순서 */
    private Map<UUID, Long> attached(long reservationId) {
        Map<UUID, Long> result = new LinkedHashMap<>();
        jdbc.sql("""
                        SELECT p.public_id, p.id FROM reservation_return_photos rp JOIN photos p ON p.id = rp.photo_id
                        WHERE rp.reservation_id = :id ORDER BY rp.position
                        """)
                .param("id", reservationId)
                .query(rs -> {
                    result.put(rs.getObject("public_id", UUID.class), rs.getLong("id"));
                });
        return result;
    }

    /** 요청 순서대로 둔다. 이미 붙은 사진은 그대로, 빠진 사진은 지운 표시. 파일 복사가 끼므로 마지막에 부른다 */
    private void replacePhotos(long clubId, long reservationId, long userId, List<UUID> photoIds) {
        Map<UUID, Long> before = new HashMap<>(attached(reservationId));
        List<Long> ordered = new ArrayList<>();
        for (UUID photoId : photoIds) {
            Long existing = before.remove(photoId);
            ordered.add(existing != null ? existing
                    : photos.use(photoId, userId, PhotoPurpose.CLUB_ITEM, clubId));
        }
        photos.discardReturnPhotos(reservationId, before.values());
        jdbc.sql("DELETE FROM reservation_return_photos WHERE reservation_id = :id").param("id", reservationId).update();
        for (int i = 0; i < ordered.size(); i++) {
            jdbc.sql("""
                            INSERT INTO reservation_return_photos (club_id, reservation_id, photo_id, position)
                            VALUES (:club, :reservation, :photo, :position)
                            """)
                    .param("club", clubId)
                    .param("reservation", reservationId)
                    .param("photo", ordered.get(i))
                    .param("position", i)
                    .update();
        }
    }
}
