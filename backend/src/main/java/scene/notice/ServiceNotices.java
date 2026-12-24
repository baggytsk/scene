package scene.notice;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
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

/**
 * 서비스 공지 (FN-51). 누구나 읽고 서비스 관리자가 쓴다.
 * 중요 공지는 약관 변경을 미리 알린 기록이라 올린 뒤 고칠 수 없다: 틀렸으면 내리고 새로 올린다.
 */
@Service
public class ServiceNotices {

    static final int PAGE_SIZE = 20;
    /** 응답을 못 받고 다시 눌러도 전원에게 두 번 알리지 않게, 이 안에 같은 제목이 있으면 막는다 */
    static final Duration SAME_TITLE = Duration.ofMinutes(10);

    private final JdbcClient jdbc;
    private final NotificationWriter notifications;
    private final Clock clock;

    ServiceNotices(JdbcClient jdbc, NotificationWriter notifications, Clock clock) {
        this.jdbc = jdbc;
        this.notifications = notifications;
        this.clock = clock;
    }

    public record ServiceNoticeItem(UUID noticeId, String title, boolean important, Instant publishedAt,
            @Nullable Instant editedAt) {
    }

    public record ServiceNoticePage(List<ServiceNoticeItem> items, @Nullable String nextCursor) {
    }

    public record ServiceNotice(UUID noticeId, String title, String body, boolean important, Instant publishedAt,
            @Nullable Instant editedAt) {
    }

    /** 최신순 */
    @Transactional(readOnly = true)
    public ServiceNoticePage list(@Nullable String cursor) {
        List<Row> rows = jdbc.sql("""
                        SELECT * FROM service_notices
                        WHERE removed_at IS NULL AND (CAST(:before AS bigint) IS NULL OR id < :before)
                        ORDER BY id DESC
                        LIMIT :limit
                        """)
                .param("before", cursor == null ? null : IdCursor.decode(cursor))
                .param("limit", PAGE_SIZE + 1)
                .query(ServiceNotices::row)
                .list();
        List<Row> page = rows.subList(0, Math.min(rows.size(), PAGE_SIZE));
        String next = rows.size() > PAGE_SIZE ? IdCursor.encode(page.getLast().id()) : null;
        return new ServiceNoticePage(page.stream().map(Row::notice)
                .map(n -> new ServiceNoticeItem(n.noticeId(), n.title(), n.important(), n.publishedAt(), n.editedAt()))
                .toList(), next);
    }

    @Transactional(readOnly = true)
    public ServiceNotice get(UUID noticeId) {
        return find(noticeId, "").notice();
    }

    /** 중요 공지면 같은 트랜잭션에서 활동 회원 전원에게 알림을 쓴다 */
    @RequiresServiceAdmin
    @Transactional
    public ServiceNotice publish(long adminUserId, String title, String body, boolean important) {
        Instant now = clock.instant();
        boolean justPublished = jdbc.sql("""
                        SELECT EXISTS (SELECT 1 FROM service_notices
                                       WHERE title = :title AND removed_at IS NULL AND published_at > :since)
                        """)
                .param("title", title)
                .param("since", Timestamp.from(now.minus(SAME_TITLE)))
                .query(Boolean.class)
                .single();
        if (justPublished) {
            throw new SceneException(ErrorCode.SERVICE_NOTICE_DUPLICATE);
        }
        Row row = jdbc.sql("""
                        INSERT INTO service_notices (title, body, important, written_by_user_id, published_at)
                        VALUES (:title, :body, :important, :admin, :now)
                        RETURNING *
                        """)
                .param("title", title)
                .param("body", body)
                .param("important", important)
                .param("admin", adminUserId)
                .param("now", Timestamp.from(now))
                .query(ServiceNotices::row)
                .single();
        if (important) {
            notifications.writeToAllActive(NotificationType.SERVICE_NOTICE, NotificationTarget.serviceNotice(row.id()), now);
        }
        return row.notice();
    }

    /** 일반 공지만. 고치기 전 글을 남기고, 게시 시각은 그대로 둔다 */
    @RequiresServiceAdmin
    @Transactional
    public ServiceNotice edit(long adminUserId, UUID noticeId, String title, String body) {
        Row before = find(noticeId, " FOR UPDATE");
        if (before.notice().important()) {
            throw new SceneException(ErrorCode.SERVICE_NOTICE_LOCKED);
        }
        if (before.notice().title().equals(title) && before.notice().body().equals(body)) {
            return before.notice();
        }
        Timestamp now = Timestamp.from(clock.instant());
        jdbc.sql("""
                        INSERT INTO service_notice_revisions (notice_id, title, body, replaced_at, replaced_by_user_id)
                        VALUES (:id, :title, :body, :now, :admin)
                        """)
                .param("id", before.id())
                .param("title", before.notice().title())
                .param("body", before.notice().body())
                .param("now", now)
                .param("admin", adminUserId)
                .update();
        return jdbc.sql("UPDATE service_notices SET title = :title, body = :body, edited_at = :now WHERE id = :id RETURNING *")
                .param("id", before.id())
                .param("title", title)
                .param("body", body)
                .param("now", now)
                .query(ServiceNotices::row)
                .single()
                .notice();
    }

    /** 내리기. 행은 남고, 이미 쓴 알림은 '내린 공지'로 보인다 (아직 안 나간 푸시는 나가지 않는다) */
    @RequiresServiceAdmin
    @Transactional
    public void remove(long adminUserId, UUID noticeId) {
        Row row = find(noticeId, " FOR UPDATE");
        jdbc.sql("UPDATE service_notices SET removed_at = :now, removed_by_user_id = :admin WHERE id = :id")
                .param("now", Timestamp.from(clock.instant()))
                .param("admin", adminUserId)
                .param("id", row.id())
                .update();
    }

    private Row find(UUID noticeId, String lock) {
        return jdbc.sql("SELECT * FROM service_notices WHERE public_id = :notice AND removed_at IS NULL" + lock)
                .param("notice", noticeId)
                .query(ServiceNotices::row)
                .optional()
                .orElseThrow(() -> new SceneException(ErrorCode.SERVICE_NOTICE_NOT_FOUND));
    }

    private static Row row(ResultSet rs, int n) throws SQLException {
        Timestamp edited = rs.getTimestamp("edited_at");
        return new Row(rs.getLong("id"), new ServiceNotice(rs.getObject("public_id", UUID.class), rs.getString("title"),
                rs.getString("body"), rs.getBoolean("important"), rs.getTimestamp("published_at").toInstant(),
                edited == null ? null : edited.toInstant()));
    }

    private record Row(long id, ServiceNotice notice) {
    }
}
