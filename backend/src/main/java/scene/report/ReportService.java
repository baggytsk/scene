package scene.report;

import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import scene.common.error.ErrorCode;
import scene.common.error.SceneException;
import scene.notification.NotificationTarget;
import scene.notification.NotificationType;
import scene.notification.NotificationWriter;

/** 신고 접수 (FN-7). 처리는 {@link ReportHandlingService} */
@Service
public class ReportService {

    private final Map<ReportTargetType, ReportableContent> contents;
    private final JdbcClient jdbc;
    private final NotificationWriter notifications;
    private final Clock clock;

    ReportService(List<ReportableContent> contents, JdbcClient jdbc, NotificationWriter notifications, Clock clock) {
        this.contents = byType(contents);
        this.jdbc = jdbc;
        this.notifications = notifications;
        this.clock = clock;
    }

    static Map<ReportTargetType, ReportableContent> byType(List<ReportableContent> contents) {
        Map<ReportTargetType, ReportableContent> result = new EnumMap<>(ReportTargetType.class);
        contents.forEach(c -> result.put(c.type(), c));
        if (result.size() != ReportTargetType.values().length) {
            throw new IllegalStateException("구현하지 않은 신고 대상이 있음: " + result.keySet());
        }
        return result;
    }

    /** @param clubId 회원을 부원 목록에서 신고할 때만 (그 동아리 프로필도 사본에 남는다) */
    public record NewReport(ReportTargetType targetType, UUID targetId, @Nullable UUID clubId, ReportReason reason,
            @Nullable String detail) {
    }

    @Transactional
    public void report(long userId, NewReport input) {
        if (input.reason() == ReportReason.OTHER && input.detail() == null) {
            throw new SceneException(ErrorCode.VALIDATION_FAILED,
                    Map.of("errors", List.of(Map.of("field", "detail", "reason", "어떤 문제인지 적어 주세요."))));
        }
        ReportableContent content = contents.get(input.targetType());
        ReportableContent.Found found = content.find(input.targetId(), userId, input.clubId()).orElseThrow(ReportService::notFound);
        ReportableContent.Content now = content.current(found.id(), found.clubId()).orElseThrow(ReportService::notFound);
        if (now.authorId() == userId) {
            throw new SceneException(ErrorCode.REPORT_OWN_CONTENT);
        }
        boolean waiting = jdbc.sql("""
                        SELECT EXISTS (SELECT 1 FROM reports
                                       WHERE target_type = :type AND target_id = :target AND status = 'OPEN')
                        """)
                .param("type", input.targetType().name())
                .param("target", found.id())
                .query(Boolean.class)
                .single();
        Instant at = clock.instant();
        long reportId = jdbc.sql("""
                        INSERT INTO reports (reporter_user_id, target_type, target_id, target_user_id, club_id, reason,
                                             detail, snapshot_text, snapshot_photo_ids, created_at)
                        VALUES (:reporter, :type, :target, :author, :club, :reason, :detail, :text, :photos, :now)
                        ON CONFLICT DO NOTHING
                        RETURNING id
                        """)
                .param("reporter", userId)
                .param("type", input.targetType().name())
                .param("target", found.id())
                .param("author", now.authorId())
                .param("club", found.clubId())
                .param("reason", input.reason().name())
                .param("detail", input.detail())
                .param("text", now.text())
                .param("photos", now.photoIds().toArray(Long[]::new))
                .param("now", Timestamp.from(at))
                .query(Long.class)
                .optional()
                .orElseThrow(() -> new SceneException(ErrorCode.ALREADY_REPORTED));
        if (!waiting) {
            List<Long> admins = jdbc.sql("""
                            SELECT a.user_id FROM service_admins a JOIN users u ON u.id = a.user_id
                            WHERE u.status = 'ACTIVE'
                            """)
                    .query(Long.class)
                    .list();
            // 누가 신고했는지는 관리자에게도 보이지 않는다
            notifications.write(admins, NotificationType.REPORT_RECEIVED, NotificationTarget.report(reportId), null,
                    null, at);
        }
    }

    private static SceneException notFound() {
        return new SceneException(ErrorCode.REPORT_TARGET_NOT_FOUND);
    }
}
