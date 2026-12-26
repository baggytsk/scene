package scene.board;

import java.sql.Timestamp;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import scene.club.ClubPermission;
import scene.club.RequiresClubMember;
import scene.club.RequiresClubPermission;
import scene.common.error.ErrorCode;
import scene.common.error.SceneException;
import scene.common.time.SceneTime;
import scene.notification.NotificationTarget;
import scene.notification.NotificationType;
import scene.notification.NotificationWriter;

/**
 * 글 · 공지 쓰기 · 고치기 · 지우기 · 고정 · 좋아요 (FN-5).
 * 권한이 종류 · 작성자에 따라 갈리므로 애너테이션은 부원 확인만 하고, 잠근 뒤 {@link BoardStore#writer}로 다시 본다.
 * 알림 행은 트랜잭션 맨 끝에 쓴다 (공지는 부원 수만큼 INSERT라 그동안 동아리 행 잠금을 쥔다).
 */
@Service
public class PostService {

    static final int PIN_LIMIT = 3;
    static final Duration SCHEDULE_MAX = Duration.ofDays(31);

    private final BoardStore store;
    private final JdbcClient jdbc;
    private final NotificationWriter notifications;
    private final Clock clock;

    PostService(BoardStore store, JdbcClient jdbc, NotificationWriter notifications, Clock clock) {
        this.store = store;
        this.jdbc = jdbc;
        this.notifications = notifications;
        this.clock = clock;
    }

    /** 새 글. 입력 글자는 컨트롤러 요청에서 정규화 · 길이 검사를 마쳤다 */
    public record NewPost(PostKind kind, String title, String body, boolean pinned, @Nullable PostSchedule schedule,
            List<UUID> photoIds, @Nullable UUID categoryId) {
    }

    /** 고친 글 (통째로). 종류 · 고정은 못 바꾼다. {@code photoIds} · {@code category}가 없으면 그대로 */
    public record PostEdit(String title, String body, @Nullable PostSchedule schedule,
            @Nullable List<UUID> photoIds, @Nullable CategoryChoice category) {
    }

    /** 고른 카테고리. {@code categoryId}가 비면 일반 */
    public record CategoryChoice(@Nullable UUID categoryId) {
    }

    /** 글은 글쓰기, 공지는 공지 작성 권한 하나. 고정으로 쓰다 3개가 넘으면 409로 전체를 되돌린다 */
    @RequiresClubMember
    @Transactional
    public PostDetail create(UUID clubId, long userId, NewPost input) {
        checkNoticeFields(input.kind(), input.pinned(), input.schedule());
        checkCategory(input.kind(), input.categoryId());
        long club = store.lockClub(clubId, input.pinned());
        BoardStore.Writer writer = store.writer(club, userId);
        writer.require(permissionFor(input.kind()));
        if (input.pinned() && store.pinnedCount(club) >= PIN_LIMIT) {
            throw new SceneException(ErrorCode.PIN_LIMIT);
        }
        Long category = input.categoryId() == null ? null : store.categoryId(club, input.categoryId());
        Instant now = clock.instant();
        PostSchedule s = input.schedule();
        record Created(long id, UUID publicId) {
        }
        Created created = jdbc.sql("""
                        INSERT INTO posts (club_id, author_user_id, kind, title, body, pinned_at,
                                           schedule_starts_at, schedule_ends_at, schedule_all_day, schedule_place,
                                           category_id, created_at, updated_at)
                        VALUES (:club, :author, :kind, :title, :body, :pinnedAt,
                                :startsAt, :endsAt, :allDay, :place, :category, :now, :now)
                        RETURNING id, public_id
                        """)
                .param("club", club)
                .param("author", userId)
                .param("kind", input.kind().name())
                .param("title", input.title())
                .param("body", input.body())
                .param("pinnedAt", input.pinned() ? Timestamp.from(now) : null)
                .param("startsAt", s == null ? null : Timestamp.from(s.startsAt()))
                .param("endsAt", s == null || s.endsAt() == null ? null : Timestamp.from(s.endsAt()))
                .param("allDay", s != null && s.allDay())
                .param("place", s == null ? null : s.place())
                .param("category", category)
                .param("now", Timestamp.from(now))
                .query((rs, n) -> new Created(rs.getLong("id"), rs.getObject("public_id", UUID.class)))
                .single();
        if (input.kind() == PostKind.NOTICE) {
            notifications.write(store.activeMembersExcept(club, userId), NotificationType.NOTICE_POSTED,
                    NotificationTarget.post(created.id()), null, userId, now);
        }
        store.replacePhotos(club, created.id(), userId, input.photoIds());
        return store.detail(club, created.publicId(), userId);
    }

    /** 작성자만, 지금 그 종류를 쓸 권한이 있을 때. 일정이 새로 생기거나 바뀌면 부원에게 알린다 */
    @RequiresClubMember
    @Transactional
    public PostDetail update(UUID clubId, long userId, UUID postId, PostEdit input) {
        long club = store.lockClub(clubId, false);
        BoardStore.Writer writer = store.writer(club, userId);
        BoardStore.LockedPost post = store.lockPost(club, postId);
        if (post.authorId() != userId) {
            throw new SceneException(ErrorCode.FORBIDDEN);
        }
        writer.require(permissionFor(post.kind()));
        checkNoticeFields(post.kind(), false, input.schedule());
        Instant now = clock.instant();
        PostSchedule s = input.schedule();
        jdbc.sql("""
                        UPDATE posts
                        SET title = :title, body = :body, schedule_starts_at = :startsAt, schedule_ends_at = :endsAt,
                            schedule_all_day = :allDay, schedule_place = :place, edited_at = :now, updated_at = :now
                        WHERE id = :id
                        """)
                .param("title", input.title())
                .param("body", input.body())
                .param("startsAt", s == null ? null : Timestamp.from(s.startsAt()))
                .param("endsAt", s == null || s.endsAt() == null ? null : Timestamp.from(s.endsAt()))
                .param("allDay", s != null && s.allDay())
                .param("place", s == null ? null : s.place())
                .param("now", Timestamp.from(now))
                .param("id", post.id())
                .update();
        if (s != null && timeChanged(post.schedule(), s)) {
            notifications.write(store.activeMembersExcept(club, userId), NotificationType.NOTICE_SCHEDULE_CHANGED,
                    NotificationTarget.post(post.id()), null, userId, now);
        }
        if (input.category() != null) {
            UUID chosen = input.category().categoryId();
            checkCategory(post.kind(), chosen);
            jdbc.sql("UPDATE posts SET category_id = :category WHERE id = :id")
                    .param("category", chosen == null ? null : store.categoryId(club, chosen))
                    .param("id", post.id())
                    .update();
        }
        if (input.photoIds() != null) {
            store.replacePhotos(club, post.id(), userId, input.photoIds());
        }
        return store.detail(club, postId, userId);
    }

    /** 작성자 · 남의 공지는 공지 작성, 남의 글은 게시글 관리 권한자. 남이 지우면 누가 지웠는지 남기고 작성자에게 알린다 */
    @RequiresClubMember
    @Transactional
    public void delete(UUID clubId, long userId, UUID postId) {
        long club = store.lockClub(clubId, false);
        BoardStore.Writer writer = store.writer(club, userId);
        BoardStore.LockedPost post = store.lockPost(club, postId);
        boolean mine = post.authorId() == userId;
        if (!mine) {
            writer.require(post.kind() == PostKind.NOTICE ? ClubPermission.NOTICE_MANAGE : ClubPermission.POST_MANAGE);
        }
        Instant now = clock.instant();
        jdbc.sql("""
                        UPDATE posts SET deleted_at = :now, deleted_by_user_id = :user, pinned_at = NULL, updated_at = :now
                        WHERE id = :id
                        """)
                .param("now", Timestamp.from(now))
                .param("user", userId)
                .param("id", post.id())
                .update();
        store.discardPhotos(post.id());
        if (!mine && store.isActiveMember(club, post.authorId())) {
            notifications.write(List.of(post.authorId()), NotificationType.POST_REMOVED,
                    NotificationTarget.post(post.id()), null, userId, now);
        }
    }

    /** 공지만. 이미 고정이면 그대로(시각 안 바꿈). 자기 빼고 3개면 409 */
    @RequiresClubPermission(ClubPermission.NOTICE_MANAGE)
    @Transactional
    public void pin(UUID clubId, long userId, UUID postId) {
        long club = store.lockClub(clubId, true);
        store.writer(club, userId).require(ClubPermission.NOTICE_MANAGE);
        BoardStore.LockedPost post = store.lockPost(club, postId);
        if (post.kind() != PostKind.NOTICE) {
            throw new SceneException(ErrorCode.POST_NOT_NOTICE);
        }
        if (post.pinned()) {
            return;
        }
        if (store.pinnedCount(club) >= PIN_LIMIT) {
            throw new SceneException(ErrorCode.PIN_LIMIT);
        }
        setPinned(post.id(), clock.instant());
    }

    /** 이미 풀렸으면 그대로 */
    @RequiresClubPermission(ClubPermission.NOTICE_MANAGE)
    @Transactional
    public void unpin(UUID clubId, long userId, UUID postId) {
        long club = store.lockClub(clubId, true);
        store.writer(club, userId).require(ClubPermission.NOTICE_MANAGE);
        BoardStore.LockedPost post = store.lockPost(club, postId);
        if (post.kind() != PostKind.NOTICE) {
            throw new SceneException(ErrorCode.POST_NOT_NOTICE);
        }
        if (post.pinned()) {
            setPinned(post.id(), null);
        }
    }

    /** 좋아요 (뷰어 포함 부원). 멱등 */
    @RequiresClubMember
    @Transactional
    public void like(UUID clubId, long userId, UUID postId) {
        long club = store.clubId(clubId);
        long post = store.postId(club, postId);
        jdbc.sql("""
                        INSERT INTO post_likes (club_id, post_id, user_id, created_at) VALUES (:club, :post, :user, :now)
                        ON CONFLICT DO NOTHING
                        """)
                .param("club", club)
                .param("post", post)
                .param("user", userId)
                .param("now", Timestamp.from(clock.instant()))
                .update();
    }

    @RequiresClubMember
    @Transactional
    public void unlike(UUID clubId, long userId, UUID postId) {
        long club = store.clubId(clubId);
        long post = store.postId(club, postId);
        jdbc.sql("DELETE FROM post_likes WHERE post_id = :post AND user_id = :user")
                .param("post", post)
                .param("user", userId)
                .update();
    }

    private void setPinned(long postId, @Nullable Instant at) {
        jdbc.sql("UPDATE posts SET pinned_at = :at, updated_at = :now WHERE id = :id")
                .param("at", at == null ? null : Timestamp.from(at))
                .param("now", Timestamp.from(clock.instant()))
                .param("id", postId)
                .update();
    }

    private static ClubPermission permissionFor(PostKind kind) {
        return kind == PostKind.NOTICE ? ClubPermission.NOTICE_MANAGE : ClubPermission.POST_WRITE;
    }

    /** 카테고리는 글에만 */
    private static void checkCategory(PostKind kind, @Nullable UUID categoryId) {
        if (kind == PostKind.NOTICE && categoryId != null) {
            throw new SceneException(ErrorCode.VALIDATION_FAILED);
        }
    }

    /** 고정 · 일정은 공지만. 일정은 끝이 시작보다 뒤 · 31일 이하 · 종일이면 둘 다 서울 0시이고 끝이 있다 */
    static void checkNoticeFields(PostKind kind, boolean pinned, @Nullable PostSchedule schedule) {
        if (kind != PostKind.NOTICE && (pinned || schedule != null)) {
            throw new SceneException(ErrorCode.VALIDATION_FAILED);
        }
        if (schedule == null) {
            return;
        }
        Instant ends = schedule.endsAt();
        if (ends != null && (!ends.isAfter(schedule.startsAt())
                || Duration.between(schedule.startsAt(), ends).compareTo(SCHEDULE_MAX) > 0)) {
            throw new SceneException(ErrorCode.VALIDATION_FAILED);
        }
        if (schedule.allDay() && (ends == null || !midnight(schedule.startsAt()) || !midnight(ends))) {
            throw new SceneException(ErrorCode.VALIDATION_FAILED);
        }
    }

    private static boolean midnight(Instant at) {
        return SceneTime.startOf(SceneTime.date(at)).equals(at);
    }

    /** 시작 · 끝 · 종일 중 하나라도 새로 생기거나 바뀜 (장소만은 아님) */
    private static boolean timeChanged(@Nullable PostSchedule before, PostSchedule after) {
        return before == null || !before.startsAt().equals(after.startsAt())
                || !Objects.equals(before.endsAt(), after.endsAt()) || before.allDay() != after.allDay();
    }
}
