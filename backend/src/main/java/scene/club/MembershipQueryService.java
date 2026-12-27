package scene.club;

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
import scene.block.UserBlocks;
import scene.common.error.ErrorCode;
import scene.common.error.SceneException;
import scene.photo.PhotoKeys;
import scene.photo.PhotoUrls;
import scene.reservation.ResourceKind;

/** 내 동아리 목록 · 가입 신청 목록. 30일 지난 신청은 읽을 때 대기로 보지 않는다 */
@Service
public class MembershipQueryService {

    private final JdbcClient jdbc;
    private final PhotoUrls photoUrls;
    private final JoinQuestionService questions;
    private final Clock clock;

    MembershipQueryService(JdbcClient jdbc, PhotoUrls photoUrls, JoinQuestionService questions, Clock clock) {
        this.jdbc = jdbc;
        this.photoUrls = photoUrls;
        this.questions = questions;
        this.clock = clock;
    }

    /** 이보다 많으면 앱이 '99+'로 보인다 */
    static final int MAX_NEW_POSTS = 100;

    /**
     * 내 동아리 한 줄. 역할은 활동일 때만, 신청 시각은 대기일 때만.
     *
     * @param nickname     이 동아리에서 쓰는 닉네임. 따로 정하지 않았으면 회원 닉네임. 언제나 있지만, 되돌린 서버에는 없어 앱이 없을 때를 다루게 선택으로 둔다
     * @param newPostCount 게시판에서 마지막으로 본 글보다 새 글 (내 글 · 차단한 사람의 자유 글 빼고, 100까지). 활동일 때만
     * @param lastActiveAt 동아리의 마지막 활동. {@code nickname}과 같은 까닭으로 선택
     * @param pendingApprovals 가입 신청 · 예약 승인 · 물품 대여 가운데 내 권한으로 처리할 수 있는 대기의 합. 그런 권한이 없으면 비움
     * @param joinedAt     내가 가입한 때. 활동일 때만 (나갔다가 다시 신청한 대기에는 전에 가입한 때가 남아 있다)
     */
    public record MyClub(UUID clubId, String name, ClubType type, ClubView.@Nullable SchoolRef school,
            @Nullable String coverThumbUrl, MembershipStatus status, @Nullable RoleRef role, boolean owner,
            @Nullable Instant appliedAt, @Nullable Integer newPostCount, @Nullable String nickname,
            @Nullable Instant lastActiveAt, @Nullable Integer pendingApprovals, @Nullable Instant joinedAt) {
    }

    /** 부원의 역할. 이름은 바꿀 수 있어 운영진인지 · 매니저(한 사람만 쓰는 역할)인지는 표시로 본다 */
    public record RoleRef(UUID roleId, String name, boolean staff, boolean manager) {

        /** {@code role_public_id · role_name · role_staff · role_manager} 열 */
        static RoleRef of(ResultSet rs) throws SQLException {
            return new RoleRef(rs.getObject("role_public_id", UUID.class), rs.getString("role_name"),
                    rs.getBoolean("role_staff"), rs.getBoolean("role_manager"));
        }
    }

    public record Items<T>(List<T> items) {
    }

    /** 답이 없는 까닭: 질문을 모르는 옛 앱(또는 질문을 정하기 전)의 신청 · 바로 가입 동아리라 묻지 않음 */
    public enum WithoutAnswers {
        OLD_APP, AUTO_JOIN
    }

    /**
     * 가입 신청 한 줄. 닉네임은 동아리 닉네임, 없으면 전역 닉네임.
     *
     * @param answers        적은 답만, 신청할 때의 질문 글과 함께
     * @param withoutAnswers 질문이 있는 동아리인데 묻지 못한 신청만
     */
    public record Applicant(UUID userId, String nickname, String realName, @Nullable String bio,
            @Nullable String reason, @Nullable String profilePhotoUrl, Instant appliedAt, boolean previouslyKicked,
            List<JoinQuestion.Answer> answers, @Nullable WithoutAnswers withoutAnswers) {
    }

    /** 거절된 신청을 본인에게 보이는 기간 (알림함과 같음) */
    static final Duration REJECTED_VISIBLE = Duration.ofDays(90);

    /** 끝난 멤버십의 마지막 거절 기록 */
    private static final String REJECTION = """
            LEFT JOIN LATERAL (
                SELECT created_at, reason, reason_shared FROM membership_history
                WHERE club_id = m.club_id AND user_id = m.user_id AND action = 'REJECTED'
                ORDER BY id DESC LIMIT 1) h ON m.status = 'INACTIVE'
            """;

    /** 아직 본인에게 보이는 거절 */
    private static final String REJECTED =
            "m.status = 'INACTIVE' AND m.end_reason = 'REJECTED' AND h.created_at > :rejected";

    public enum MyApplicationStatus {
        PENDING, REJECTED
    }

    /** 내 신청. 대기면 낸 내용, 거절이면 날짜와 전달된 사유. 누가 거절했는지는 싣지 않는다 */
    public record MyJoinApplication(MyApplicationStatus status, @Nullable Instant appliedAt, @Nullable String nickname,
            @Nullable String reason, List<JoinQuestion.Answer> answers, @Nullable Instant rejectedAt,
            @Nullable String rejectReason) {
    }

    public record MyApplicationResponse(@Nullable MyJoinApplication application) {
    }

    /** 활동 먼저(최근 활동 순), 그 뒤 30일 안 대기(최근 신청순). 지운 동아리는 빠진다 */
    @Transactional(readOnly = true)
    public Items<MyClub> myClubs(long userId) {
        Instant now = clock.instant();
        List<MyClub> items = jdbc.sql("""
                        SELECT c.public_id, c.name, c.type, s.public_id AS school_public_id, s.name AS school_name,
                               p.public_id AS cover_public_id, m.status, r.public_id AS role_public_id,
                               r.name AS role_name, r.staff AS role_staff, r.member_user_id IS NOT NULL AS role_manager,
                               c.owner_user_id = m.user_id AS owner, m.applied_at, m.joined_at,
                               coalesce(m.nickname, u.nickname) AS nickname,
                               (SELECT count(*) FROM (
                                    SELECT 1 FROM posts po
                                    WHERE m.status = 'ACTIVE' AND po.club_id = m.club_id AND po.deleted_at IS NULL
                                      AND CASE WHEN m.board_seen_post_id IS NULL THEN po.created_at > m.joined_at
                                               ELSE po.id > m.board_seen_post_id END
                                      AND po.author_user_id <> m.user_id
                                      AND (po.kind = 'NOTICE' OR NOT {blockedAuthor})
                                    LIMIT :maxNew) fresh) AS new_posts,
                               {lastActiveAt} AS last_active_at,
                               CASE WHEN can.members THEN
                                    (SELECT count(*) FROM club_memberships am
                                     JOIN users au ON au.id = am.user_id AND au.status = 'ACTIVE'
                                     WHERE am.club_id = c.id AND am.status = 'PENDING' AND am.applied_at > :cutoff)
                               END AS pending_members,
                               CASE WHEN can.reservations THEN
                                    (SELECT count(*) FROM reservations pr
                                     JOIN resources ps ON ps.id = pr.resource_id AND ps.deleted_at IS NULL
                                     WHERE pr.club_id = c.id AND pr.status = 'PENDING'
                                       AND pr.starts_at > CASE ps.kind WHEN 'ITEM' THEN CAST(:itemOpenAfter AS timestamptz)
                                                                       ELSE CAST(:spaceOpenAfter AS timestamptz) END)
                               END AS pending_reservations
                        FROM club_memberships m
                        JOIN clubs c ON c.id = m.club_id AND c.deleted_at IS NULL
                        JOIN users u ON u.id = m.user_id
                        LEFT JOIN schools s ON s.id = c.school_id
                        LEFT JOIN photos p ON p.id = c.cover_photo_id
                        LEFT JOIN club_roles r ON r.club_id = m.club_id AND r.id = m.role_id
                        LEFT JOIN LATERAL (
                            SELECT c.owner_user_id = m.user_id
                                       OR coalesce(bool_or(cp.permission = 'MEMBER_MANAGE'), false) AS members,
                                   c.owner_user_id = m.user_id
                                       OR coalesce(bool_or(cp.permission = 'RESERVATION_APPROVE'), false) AS reservations
                            FROM club_role_permissions cp WHERE cp.role_id = m.role_id) can ON m.status = 'ACTIVE'
                        WHERE m.user_id = :user
                          AND (m.status = 'ACTIVE'
                               OR (m.status = 'PENDING' AND (m.applied_at IS NULL OR m.applied_at > :cutoff)))
                        ORDER BY m.status = 'ACTIVE' DESC, CASE WHEN m.status = 'PENDING' THEN m.applied_at END DESC,
                                 last_active_at DESC, c.id
                        """.replace("{lastActiveAt}", ClubActivity.LAST_ACTIVE_AT).replace("{blockedAuthor}", UserBlocks.blockedByViewer("po.author_user_id")))
                .param("user", userId)
                .param("viewer", userId)
                .param("maxNew", MAX_NEW_POSTS)
                .param("cutoff", cutoff())
                .param("asOf", Timestamp.from(now))
                .param("spaceOpenAfter", Timestamp.from(ResourceKind.SPACE.openAfter(now)))
                .param("itemOpenAfter", Timestamp.from(ResourceKind.ITEM.openAfter(now)))
                .query((rs, n) -> {
                    UUID school = rs.getObject("school_public_id", UUID.class);
                    UUID cover = rs.getObject("cover_public_id", UUID.class);
                    UUID role = rs.getObject("role_public_id", UUID.class);
                    MembershipStatus status = MembershipStatus.valueOf(rs.getString("status"));
                    Timestamp applied = rs.getTimestamp("applied_at");
                    Timestamp joined = rs.getTimestamp("joined_at");
                    return new MyClub(rs.getObject("public_id", UUID.class), rs.getString("name"),
                            ClubType.valueOf(rs.getString("type")),
                            school == null ? null : new ClubView.SchoolRef(school, rs.getString("school_name")),
                            cover == null ? null : photoUrls.published(cover, PhotoKeys.Variant.THUMB), status,
                            role == null ? null : RoleRef.of(rs),
                            rs.getBoolean("owner"),
                            status == MembershipStatus.PENDING && applied != null ? applied.toInstant() : null,
                            status == MembershipStatus.ACTIVE ? rs.getInt("new_posts") : null,
                            rs.getString("nickname"), rs.getTimestamp("last_active_at").toInstant(),
                            sum(rs.getObject("pending_members", Long.class),
                                    rs.getObject("pending_reservations", Long.class)),
                            status == MembershipStatus.ACTIVE && joined != null ? joined.toInstant() : null);
                })
                .list();
        return new Items<>(items);
    }

    /** 둘 다 비면(권한 없음) 비움 */
    private static @Nullable Integer sum(@Nullable Long members, @Nullable Long reservations) {
        return members == null && reservations == null ? null
                : Math.toIntExact((members == null ? 0 : members) + (reservations == null ? 0 : reservations));
    }

    /** 본인 신청. 다시 신청하면 거절된 것은 사라지고, 취소 · 만료 · 끝난 활동은 보이지 않는다 */
    @NoClubPermission("본인 신청 보기")
    @Transactional(readOnly = true)
    public MyApplicationResponse myApplication(UUID clubId, long userId) {
        long club = clubId(clubId);
        return new MyApplicationResponse(jdbc.sql("""
                        SELECT m.status, m.applied_at, coalesce(m.nickname, u.nickname) AS nickname, m.apply_reason,
                               m.apply_answers::text AS answers, h.created_at AS rejected_at,
                               CASE WHEN h.reason_shared THEN h.reason END AS reject_reason
                        FROM club_memberships m
                        JOIN users u ON u.id = m.user_id
                        {rejection}
                        WHERE m.club_id = :club AND m.user_id = :user
                          AND ((m.status = 'PENDING' AND (m.applied_at IS NULL OR m.applied_at > :cutoff))
                               OR ({rejected}))
                        """.replace("{rejection}", REJECTION).replace("{rejected}", REJECTED))
                .param("club", club)
                .param("user", userId)
                .param("cutoff", cutoff())
                .param("rejected", rejectedSince())
                .query((rs, n) -> {
                    if (MembershipStatus.valueOf(rs.getString("status")) == MembershipStatus.PENDING) {
                        Timestamp applied = rs.getTimestamp("applied_at");
                        return new MyJoinApplication(MyApplicationStatus.PENDING,
                                applied == null ? null : applied.toInstant(), rs.getString("nickname"),
                                rs.getString("apply_reason"), questions.parseAnswers(rs.getString("answers")), null,
                                null);
                    }
                    return new MyJoinApplication(MyApplicationStatus.REJECTED, null, null, null, List.of(),
                            rs.getTimestamp("rejected_at").toInstant(), rs.getString("reject_reason"));
                })
                .optional()
                .orElse(null));
    }

    /** 거절된 내 신청 한 줄. 사유는 전달한 것만, 누가 거절했는지는 싣지 않는다 */
    public record RejectedApplication(UUID clubId, String name, ClubType type, ClubView.@Nullable SchoolRef school,
            @Nullable String coverThumbUrl, Instant rejectedAt, @Nullable String rejectReason) {
    }

    /** 90일 안에 거절된 내 신청, 최근순. 다시 신청했거나 지운 동아리는 빠진다 ({@link #myApplication}과 같은 조건) */
    @Transactional(readOnly = true)
    public Items<RejectedApplication> rejectedApplications(long userId) {
        return new Items<>(jdbc.sql("""
                        SELECT c.public_id, c.name, c.type, s.public_id AS school_public_id, s.name AS school_name,
                               p.public_id AS cover_public_id, h.created_at AS rejected_at,
                               CASE WHEN h.reason_shared THEN h.reason END AS reject_reason
                        FROM club_memberships m
                        JOIN clubs c ON c.id = m.club_id AND c.deleted_at IS NULL
                        LEFT JOIN schools s ON s.id = c.school_id
                        LEFT JOIN photos p ON p.id = c.cover_photo_id
                        {rejection}
                        WHERE m.user_id = :user AND {rejected}
                        ORDER BY h.created_at DESC, c.id
                        """.replace("{rejection}", REJECTION).replace("{rejected}", REJECTED))
                .param("user", userId)
                .param("rejected", rejectedSince())
                .query((rs, n) -> {
                    UUID school = rs.getObject("school_public_id", UUID.class);
                    UUID cover = rs.getObject("cover_public_id", UUID.class);
                    return new RejectedApplication(rs.getObject("public_id", UUID.class), rs.getString("name"),
                            ClubType.valueOf(rs.getString("type")),
                            school == null ? null : new ClubView.SchoolRef(school, rs.getString("school_name")),
                            cover == null ? null : photoUrls.published(cover, PhotoKeys.Variant.THUMB),
                            rs.getTimestamp("rejected_at").toInstant(), rs.getString("reject_reason"));
                })
                .list());
    }

    /** 처리할 신청: 대기 · 30일 안 · 신청자가 활동 회원. 오래된 순 */
    @RequiresClubPermission(ClubPermission.MEMBER_MANAGE)
    @Transactional(readOnly = true)
    public Items<Applicant> applications(UUID clubId) {
        long club = clubId(clubId);
        List<Applicant> items = jdbc.sql("""
                        SELECT u.public_id, coalesce(m.nickname, u.nickname) AS nickname, u.real_name,
                               coalesce(m.bio, u.bio) AS bio, m.apply_reason, p.public_id AS photo_public_id, m.applied_at,
                               m.kicked_at IS NOT NULL AS kicked, m.apply_answers::text AS answers,
                               CASE WHEN m.apply_answers IS NOT NULL OR c.join_questions = '[]' THEN NULL
                                    WHEN m.kicked_at IS NOT NULL
                                         AND (c.join_policy = 'AUTO' OR m.consent_version <> :oldConsent)
                                    THEN 'AUTO_JOIN' ELSE 'OLD_APP' END AS without_answers
                        FROM club_memberships m
                        JOIN clubs c ON c.id = m.club_id
                        JOIN users u ON u.id = m.user_id AND u.status = 'ACTIVE'
                        LEFT JOIN photos p ON p.id = u.profile_photo_id
                        WHERE m.club_id = :club AND m.status = 'PENDING' AND m.applied_at > :cutoff
                        ORDER BY m.applied_at, m.id
                        """)
                .param("club", club)
                .param("cutoff", cutoff())
                .param("oldConsent", MembershipService.OLD_CONSENT_VERSION)
                .query((rs, n) -> {
                    String without = rs.getString("without_answers");
                    UUID photo = rs.getObject("photo_public_id", UUID.class);
                    return new Applicant(rs.getObject("public_id", UUID.class), rs.getString("nickname"),
                            rs.getString("real_name"), rs.getString("bio"), rs.getString("apply_reason"),
                            photo == null ? null : photoUrls.published(photo, PhotoKeys.Variant.THUMB),
                            rs.getTimestamp("applied_at").toInstant(), rs.getBoolean("kicked"),
                            questions.parseAnswers(rs.getString("answers")),
                            without == null ? null : WithoutAnswers.valueOf(without));
                })
                .list();
        return new Items<>(items);
    }

    private long clubId(UUID clubId) {
        return jdbc.sql("SELECT id FROM clubs WHERE public_id = :club AND deleted_at IS NULL")
                .param("club", clubId)
                .query(Long.class)
                .optional()
                .orElseThrow(() -> new SceneException(ErrorCode.CLUB_NOT_FOUND));
    }

    private Timestamp rejectedSince() {
        return Timestamp.from(clock.instant().minus(REJECTED_VISIBLE));
    }

    private Timestamp cutoff() {
        return Timestamp.from(clock.instant().minus(ClubQueryService.APPLICATION_TTL));
    }
}
