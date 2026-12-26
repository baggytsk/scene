package scene.report;

import java.sql.Array;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import scene.common.error.ErrorCode;
import scene.common.error.SceneException;
import scene.common.security.RequiresServiceAdmin;
import scene.common.web.IdCursor;
import scene.notification.NotificationTarget;
import scene.notification.NotificationType;
import scene.notification.NotificationWriter;
import scene.photo.PhotoKeys;
import scene.photo.PhotoPurpose;
import scene.photo.PhotoUrls;
import scene.photo.PhotoVisibility;
import scene.user.UserStatus;

/**
 * 신고 처리 (FN-51). 같은 대상의 열린 신고는 한 묶음으로 보이고 한 번에 닫힌다. 처리한 묶음은 처리 시각이 같다.
 * 신고한 사람은 보이지 않는다 (관리자도 같은 동아리 사람일 수 있다).
 */
@Service
public class ReportHandlingService {

    static final int PAGE = 20;
    /** '지난 처리'를 세는 기간. 신고 행의 보관 기간과 같다 */
    static final Duration RECENT = ReportCleanupJob.KEEP_HANDLED;

    /** 같은 묶음에서 먼저 온 신고가 없는 행 = 묶음의 대표 */
    private static final String FIRST_OF_GROUP = """
            NOT EXISTS (SELECT 1 FROM reports o
                        WHERE o.target_type = r.target_type AND o.target_id = r.target_id AND o.id < r.id
                          AND o.handled_at IS NOT DISTINCT FROM r.handled_at)
            """;

    private final Map<ReportTargetType, ReportableContent> contents;
    private final JdbcClient jdbc;
    private final Suspensions suspensions;
    private final NotificationWriter notifications;
    private final PhotoUrls photoUrls;
    private final Clock clock;

    ReportHandlingService(List<ReportableContent> contents, JdbcClient jdbc, Suspensions suspensions,
            NotificationWriter notifications, PhotoUrls photoUrls, Clock clock) {
        this.contents = ReportService.byType(contents);
        this.jdbc = jdbc;
        this.suspensions = suspensions;
        this.notifications = notifications;
        this.photoUrls = photoUrls;
        this.clock = clock;
    }

    public enum ReportFilter {
        /** 대기, 오래된 순 */
        PENDING,
        /** 처리한 것, 최근 순 */
        DONE
    }

    /**
     * 목록 한 줄 = 대상 하나.
     *
     * @param reportId 묶음의 첫 신고. 상세 · 처리도 이것으로
     * @param preview  신고 당시 글 앞 100자
     */
    public record ReportItem(UUID reportId, ReportTargetType targetType, ReportStatus status, ReportReason reason,
            int count, String preview, @Nullable String authorNickname, @Nullable String clubName, Instant createdAt,
            @Nullable Instant handledAt) {
    }

    public record ReportPage(List<ReportItem> items, @Nullable String nextCursor) {
    }

    /** 지금 내용이 신고 당시와 같은가 */
    public enum ContentState {
        SAME, CHANGED, REMOVED
    }

    /** @param photos 신고 당시 사진 중 아직 파일이 있는 것 */
    public record ReportEntry(ReportReason reason, @Nullable String detail, Instant createdAt, String text,
            List<String> photos) {
    }

    /**
     * @param status        탈퇴 대기 · 탈퇴 완료도 그대로
     * @param recentHandled 최근 90일 동안 처리된(반려 빼고) 신고 묶음 수
     */
    public record ReportAuthor(@Nullable UUID userId, @Nullable String nickname, UserStatus status,
            boolean serviceAdmin, int recentHandled, List<PastSuspension> suspensions) {
    }

    /** @param fromThisReport 이 신고를 처리하며 한 정지 ('정지 풀기'를 보일 곳) */
    public record PastSuspension(UUID suspensionId, ReportReason reason, Instant startsAt, @Nullable Instant endsAt,
            @Nullable Instant liftedAt, boolean fromThisReport) {
    }

    public record Handling(Instant handledAt, @Nullable String handler, boolean contentRemoved) {
    }

    /** @param targetClubId 신고된 것이 동아리면 그 동아리 (이름 바로잡기 · 소유자 바꾸기로 간다) */
    public record ReportDetail(UUID reportId, ReportTargetType targetType, ReportStatus status,
            @Nullable UUID targetClubId,
            @Nullable String clubName, ContentState contentState, List<ReportEntry> entries, ReportAuthor author,
            @Nullable Handling handling) {
    }

    /** 처리를 기다리는 건수. 목록처럼 같은 대상의 신고는 하나로 센다 */
    @RequiresServiceAdmin
    @Transactional(readOnly = true)
    public int pendingCount() {
        return jdbc.sql("SELECT count(DISTINCT (target_type, target_id)) FROM reports WHERE status = 'OPEN'")
                .query(Integer.class)
                .single();
    }

    @RequiresServiceAdmin
    @Transactional(readOnly = true)
    public ReportPage list(ReportFilter filter, @Nullable String cursor) {
        boolean pending = filter == ReportFilter.PENDING;
        JdbcClient.StatementSpec statement = jdbc.sql("""
                        SELECT r.id, r.public_id, r.target_type, r.status, r.reason, left(r.snapshot_text, 100) AS preview,
                               u.nickname, c.name AS club_name, r.created_at, r.handled_at,
                               (SELECT count(*) FROM reports g
                                WHERE g.target_type = r.target_type AND g.target_id = r.target_id
                                  AND g.handled_at IS NOT DISTINCT FROM r.handled_at) AS group_count
                        FROM reports r
                        JOIN users u ON u.id = r.target_user_id
                        LEFT JOIN clubs c ON c.id = r.club_id
                        WHERE r.status %s 'OPEN' %s AND %s
                        ORDER BY r.id %s LIMIT :limit
                        """.formatted(pending ? "=" : "<>",
                        cursor == null ? "" : "AND r.id " + (pending ? ">" : "<") + " :cursor",
                        FIRST_OF_GROUP, pending ? "" : "DESC"))
                .param("limit", PAGE + 1);
        if (cursor != null) {
            statement = statement.param("cursor", IdCursor.decode(cursor));
        }
        record Line(long id, ReportItem item) {
        }
        List<Line> lines = statement.query((rs, n) -> new Line(rs.getLong("id"),
                new ReportItem(rs.getObject("public_id", UUID.class),
                        ReportTargetType.valueOf(rs.getString("target_type")),
                        ReportStatus.valueOf(rs.getString("status")), ReportReason.valueOf(rs.getString("reason")),
                        rs.getInt("group_count"), rs.getString("preview"), rs.getString("nickname"),
                        rs.getString("club_name"), rs.getTimestamp("created_at").toInstant(),
                        Suspensions.instant(rs.getTimestamp("handled_at"))))).list();
        boolean more = lines.size() > PAGE;
        List<Line> shown = more ? lines.subList(0, PAGE) : lines;
        return new ReportPage(shown.stream().map(Line::item).toList(),
                more ? IdCursor.encode(shown.getLast().id()) : null);
    }

    private record Row(long id, ReportTargetType type, long targetId, long authorId, @Nullable Long clubId,
            ReportReason reason, @Nullable String detail, String text, List<Long> photoIds, ReportStatus status,
            boolean contentRemoved, @Nullable String handler, @Nullable Instant handledAt, Instant createdAt) {
    }

    private Row find(UUID reportId) {
        return rows("r.public_id = :report", "report", reportId, "").stream().findFirst()
                .orElseThrow(() -> new SceneException(ErrorCode.REPORT_NOT_FOUND));
    }

    private List<Row> rows(String where, String name, Object value, String lock) {
        return jdbc.sql("""
                        SELECT r.*, h.nickname AS handler_nickname
                        FROM reports r LEFT JOIN users h ON h.id = r.handled_by_user_id
                        WHERE %s ORDER BY r.id %s
                        """.formatted(where, lock))
                .param(name, value)
                .query((rs, n) -> new Row(rs.getLong("id"), ReportTargetType.valueOf(rs.getString("target_type")),
                        rs.getLong("target_id"), rs.getLong("target_user_id"), rs.getObject("club_id", Long.class),
                        ReportReason.valueOf(rs.getString("reason")), rs.getString("detail"),
                        rs.getString("snapshot_text"), longs(rs, "snapshot_photo_ids"),
                        ReportStatus.valueOf(rs.getString("status")), rs.getBoolean("content_removed"),
                        rs.getString("handler_nickname"), Suspensions.instant(rs.getTimestamp("handled_at")),
                        rs.getTimestamp("created_at").toInstant()))
                .list();
    }

    /** 같은 대상 · 같은 처리의 신고들 */
    private List<Row> group(Row row) {
        return rows("""
                (r.target_type, r.target_id) = (SELECT o.target_type, o.target_id FROM reports o WHERE o.id = :report)
                AND r.handled_at IS NOT DISTINCT FROM (SELECT o.handled_at FROM reports o WHERE o.id = :report)
                """, "report", row.id(), "");
    }

    @RequiresServiceAdmin
    @Transactional(readOnly = true)
    public ReportDetail detail(UUID reportId) {
        Row row = find(reportId);
        List<Row> group = group(row);
        Optional<ReportableContent.Content> now = contents.get(row.type()).current(row.targetId(), row.clubId());
        // 마지막 신고 때의 내용과 견준다
        Row latest = group.getLast();
        ContentState state = now.isEmpty() ? ContentState.REMOVED
                : now.get().text().equals(latest.text()) && now.get().photoIds().equals(latest.photoIds())
                        ? ContentState.SAME : ContentState.CHANGED;
        Map<Long, String> photos = photos(group.stream().flatMap(r -> r.photoIds().stream()).distinct().toList());
        String clubName = row.clubId() == null ? null
                : jdbc.sql("SELECT name FROM clubs WHERE id = :club").param("club", row.clubId()).query(String.class).single();
        UUID targetClub = row.type() != ReportTargetType.CLUB ? null
                : jdbc.sql("SELECT public_id FROM clubs WHERE id = :club AND deleted_at IS NULL")
                        .param("club", row.targetId()).query(UUID.class).optional().orElse(null);
        return new ReportDetail(reportId, row.type(), row.status(), targetClub, clubName, state,
                group.stream().map(r -> new ReportEntry(r.reason(), r.detail(), r.createdAt(), r.text(),
                        r.photoIds().stream().filter(photos::containsKey).map(photos::get).toList())).toList(),
                author(authorOf(row, now), group.stream().map(Row::id).toList()),
                row.handledAt() == null ? null : new Handling(row.handledAt(), row.handler(), row.contentRemoved()));
    }

    /** 열린 동아리 신고의 책임자는 지금 소유자, 처리한 신고는 그때의 사람 */
    private static long authorOf(Row row, Optional<ReportableContent.Content> now) {
        return row.status() == ReportStatus.OPEN && now.isPresent() ? now.get().authorId() : row.authorId();
    }

    private ReportAuthor author(long userId, List<Long> reportIds) {
        List<PastSuspension> past = jdbc.sql("""
                        SELECT public_id, reason, starts_at, ends_at, lifted_at,
                               coalesce(report_id IN (:reports), false) AS from_this
                        FROM user_suspensions WHERE user_id = :user ORDER BY id DESC
                        """)
                .param("reports", reportIds)
                .param("user", userId)
                .query((rs, n) -> new PastSuspension(rs.getObject("public_id", UUID.class),
                        ReportReason.valueOf(rs.getString("reason")), rs.getTimestamp("starts_at").toInstant(),
                        Suspensions.instant(rs.getTimestamp("ends_at")),
                        Suspensions.instant(rs.getTimestamp("lifted_at")), rs.getBoolean("from_this")))
                .list();
        return jdbc.sql("""
                        SELECT u.public_id, u.nickname, u.status,
                               EXISTS (SELECT 1 FROM service_admins a WHERE a.user_id = u.id) AS service_admin,
                               (SELECT count(DISTINCT (r.target_type, r.target_id, r.handled_at)) FROM reports r
                                WHERE r.target_user_id = u.id AND r.status = 'RESOLVED' AND r.handled_at > :since)
                                   AS recent
                        FROM users u WHERE u.id = :user
                        """)
                .param("since", Timestamp.from(clock.instant().minus(RECENT)))
                .param("user", userId)
                .query((rs, n) -> new ReportAuthor(rs.getObject("public_id", UUID.class), rs.getString("nickname"),
                        UserStatus.valueOf(rs.getString("status")), rs.getBoolean("service_admin"),
                        rs.getInt("recent"), past))
                .single();
    }

    private Map<Long, String> photos(List<Long> ids) {
        Map<Long, String> result = new HashMap<>();
        if (!ids.isEmpty()) {
            jdbc.sql("SELECT id, public_id, purpose FROM photos WHERE id IN (:ids) AND files_deleted_at IS NULL")
                    .param("ids", ids)
                    .query(rs -> {
                        UUID photo = rs.getObject("public_id", UUID.class);
                        boolean open = PhotoPurpose.valueOf(rs.getString("purpose")).visibility() == PhotoVisibility.PUBLIC;
                        result.put(rs.getLong("id"), open ? photoUrls.published(photo, PhotoKeys.Variant.DISPLAY)
                                : photoUrls.internal(photo, PhotoKeys.Variant.DISPLAY));
                    });
        }
        return result;
    }

    /** 내용 지우기 · 정지 중 하나는 있어야 한다 */
    @RequiresServiceAdmin
    @Transactional
    public void resolve(UUID reportId, long adminId, boolean removeContent, @Nullable SuspensionLength suspension) {
        if (!removeContent && suspension == null) {
            throw new SceneException(ErrorCode.VALIDATION_FAILED);
        }
        List<Row> open = lockOpen(reportId);
        Row row = open.getFirst();
        Instant now = clock.instant();
        ReportableContent content = contents.get(row.type());
        if (removeContent) {
            content.lockBeforeMember(row.targetId());
        }
        Optional<ReportableContent.Content> current = content.current(row.targetId(), row.clubId());
        long author = authorOf(row, current);
        if (suspension != null) {
            suspensions.suspend(author, suspension, find(reportId).reason(), row.id(), adminId, now);
        }
        if (removeContent && current.isPresent()) {
            content.remove(row.targetId(), adminId, now);
            notifications.write(List.of(author), NotificationType.CONTENT_REMOVED, NotificationTarget.report(row.id()),
                    null, null, now);
        }
        close(open, ReportStatus.RESOLVED, author, removeContent, adminId, now);
    }

    @RequiresServiceAdmin
    @Transactional
    public void dismiss(UUID reportId, long adminId) {
        List<Row> open = lockOpen(reportId);
        close(open, ReportStatus.DISMISSED, open.getFirst().authorId(), false, adminId, clock.instant());
    }

    /** 같은 대상의 열린 신고를 모두 잡는다. 다른 관리자가 먼저 처리했으면 409와 처리한 사람 */
    private List<Row> lockOpen(UUID reportId) {
        Row seen = find(reportId);
        List<Row> open = rows("""
                r.status = 'OPEN' AND (r.target_type, r.target_id)
                    = (SELECT o.target_type, o.target_id FROM reports o WHERE o.id = :report)
                """, "report", seen.id(), "FOR UPDATE OF r");
        if (open.stream().noneMatch(r -> r.id() == seen.id())) {
            Row done = find(reportId);
            throw new SceneException(ErrorCode.REPORT_ALREADY_DONE, Map.of("result", done.status().name(),
                    "handledAt", String.valueOf(done.handledAt()), "handler", done.handler() == null ? "" : done.handler()));
        }
        return open;
    }

    private void close(List<Row> open, ReportStatus status, long author, boolean removed, long adminId, Instant now) {
        jdbc.sql("""
                        UPDATE reports SET status = :status, target_user_id = :author, content_removed = :removed,
                                           handled_by_user_id = :admin, handled_at = :now
                        WHERE id IN (:ids)
                        """)
                .param("status", status.name())
                .param("author", author)
                .param("removed", removed)
                .param("admin", adminId)
                .param("now", Timestamp.from(now))
                .param("ids", open.stream().map(Row::id).toList())
                .update();
    }

    private static List<Long> longs(ResultSet rs, String column) throws SQLException {
        Array array = rs.getArray(column);
        return Arrays.asList((Long[]) array.getArray());
    }
}
