package scene.board;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.net.URI;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.hibernate.validator.constraints.UniqueElements;
import org.jspecify.annotations.Nullable;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import scene.common.moderation.CleanText;
import scene.common.security.SceneAuthentication;
import scene.user.ProfileText;

/** 동아리 게시판 · 공지 · 일정 (FN-5). 모두 활동 부원만 */
@RestController
class BoardController {

    private final BoardQueryService queries;
    private final PostService posts;
    private final CommentService comments;
    private final PostCategoryService categories;
    private final BoardSeenService seen;

    BoardController(BoardQueryService queries, PostService posts, CommentService comments,
            PostCategoryService categories, BoardSeenService seen) {
        this.seen = seen;
        this.queries = queries;
        this.posts = posts;
        this.comments = comments;
        this.categories = categories;
    }

    // ── 카테고리 ──

    /** 동아리가 정한 카테고리, 정한 순서. 공지와 일반은 늘 있어 넣지 않는다 */
    @GetMapping("/clubs/{clubId}/post-categories")
    PostCategory.PostCategories listPostCategories(@PathVariable UUID clubId) {
        return categories.list(clubId);
    }

    /** 동아리 관리 권한. 5개까지 */
    @PostMapping("/clubs/{clubId}/post-categories")
    ResponseEntity<PostCategory> createPostCategory(SceneAuthentication user, @PathVariable UUID clubId,
            @Valid @RequestBody CategoryNameRequest body) {
        PostCategory created = categories.create(clubId, user.userId(), body.name());
        return ResponseEntity.created(URI.create("/clubs/" + clubId + "/post-categories/" + created.categoryId()))
                .body(created);
    }

    @PutMapping("/clubs/{clubId}/post-categories/{categoryId}")
    PostCategory renamePostCategory(SceneAuthentication user, @PathVariable UUID clubId, @PathVariable UUID categoryId,
            @Valid @RequestBody CategoryNameRequest body) {
        return categories.rename(clubId, user.userId(), categoryId, body.name());
    }

    /** 순서를 통째로 정한다. 지금 있는 카테고리와 다르면 409 */
    @PutMapping("/clubs/{clubId}/post-categories/order")
    PostCategory.PostCategories reorderPostCategories(SceneAuthentication user, @PathVariable UUID clubId,
            @Valid @RequestBody CategoryOrderRequest body) {
        return categories.reorder(clubId, user.userId(), body.categoryIds());
    }

    /** 그 카테고리의 글은 일반이 된다 */
    @DeleteMapping("/clubs/{clubId}/post-categories/{categoryId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void deletePostCategory(SceneAuthentication user, @PathVariable UUID clubId, @PathVariable UUID categoryId) {
        categories.delete(clubId, user.userId(), categoryId);
    }

    // ── 글 ──

    /**
     * 최신순 20개. {@code kind=NOTICE}면 공지만, {@code categoryId}는 그 카테고리만, {@code uncategorized=true}는 일반 글만.
     * {@code q}는 제목 · 본문 찾기(두 글자부터). 커서 없는 첫 페이지에만 고정 공지 (카테고리 · 일반으로 거르거나 찾으면 없음)
     */
    @GetMapping("/clubs/{clubId}/posts")
    PostPage list(SceneAuthentication user, @PathVariable UUID clubId,
            @RequestParam(required = false) @Nullable PostKind kind,
            @RequestParam(required = false) @Nullable UUID categoryId,
            @RequestParam(defaultValue = "false") boolean uncategorized,
            @RequestParam(required = false) @Nullable @Size(max = 50) String q,
            @RequestParam(required = false) @Nullable @Size(max = 64) String cursor) {
        return queries.list(clubId, user.userId(), kind, categoryId, uncategorized, q, cursor);
    }

    /** 게시판 전체 목록의 첫 쪽에서 본 가장 새 글. 새 글 수({@code GET /me/clubs}의 {@code newPostCount})의 기준 */
    @PutMapping("/clubs/{clubId}/board-seen")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void boardSeen(SceneAuthentication user, @PathVariable UUID clubId, @Valid @RequestBody BoardSeenRequest body) {
        seen.seen(clubId, user.userId(), body.postId());
    }

    @GetMapping("/clubs/{clubId}/posts/{postId}")
    PostDetail detail(SceneAuthentication user, @PathVariable UUID clubId, @PathVariable UUID postId) {
        return queries.detail(clubId, user.userId(), postId);
    }

    /** 글은 글쓰기, 공지는 공지 작성 권한. 고정 · 일정은 공지만 */
    @PostMapping("/clubs/{clubId}/posts")
    ResponseEntity<PostDetail> create(SceneAuthentication user, @PathVariable UUID clubId,
            @Valid @RequestBody NewPostRequest body) {
        PostDetail created = posts.create(clubId, user.userId(), new PostService.NewPost(body.kind(), body.title(),
                body.body(), Boolean.TRUE.equals(body.pinned()), schedule(body.schedule()),
                body.photoIds() == null ? List.of() : body.photoIds(),
                body.category() == null ? null : body.category().categoryId()));
        return ResponseEntity.created(URI.create("/clubs/" + clubId + "/posts/" + created.postId())).body(created);
    }

    /** 작성자만, 통째로. 종류 · 고정은 못 바꾼다 */
    @PutMapping("/clubs/{clubId}/posts/{postId}")
    PostDetail update(SceneAuthentication user, @PathVariable UUID clubId, @PathVariable UUID postId,
            @Valid @RequestBody PostEditRequest body) {
        return posts.update(clubId, user.userId(), postId,
                new PostService.PostEdit(body.title(), body.body(), schedule(body.schedule()), body.photoIds(),
                        body.category() == null ? null
                                : new PostService.CategoryChoice(body.category().categoryId())));
    }

    /** 작성자 · 공지 작성 권한자 */
    @DeleteMapping("/clubs/{clubId}/posts/{postId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void delete(SceneAuthentication user, @PathVariable UUID clubId, @PathVariable UUID postId) {
        posts.delete(clubId, user.userId(), postId);
    }

    /** 공지만, 3개까지. 이미 고정이면 그대로 */
    @PutMapping("/clubs/{clubId}/posts/{postId}/pin")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void pin(SceneAuthentication user, @PathVariable UUID clubId, @PathVariable UUID postId) {
        posts.pin(clubId, user.userId(), postId);
    }

    @DeleteMapping("/clubs/{clubId}/posts/{postId}/pin")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void unpin(SceneAuthentication user, @PathVariable UUID clubId, @PathVariable UUID postId) {
        posts.unpin(clubId, user.userId(), postId);
    }

    @PutMapping("/clubs/{clubId}/posts/{postId}/like")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void like(SceneAuthentication user, @PathVariable UUID clubId, @PathVariable UUID postId) {
        posts.like(clubId, user.userId(), postId);
    }

    @DeleteMapping("/clubs/{clubId}/posts/{postId}/like")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void unlike(SceneAuthentication user, @PathVariable UUID clubId, @PathVariable UUID postId) {
        posts.unlike(clubId, user.userId(), postId);
    }

    /** 아직 안 끝난 공지 일정, 시작순 (최대 50) */
    @GetMapping("/clubs/{clubId}/schedule")
    BoardLists.Schedules schedule(@PathVariable UUID clubId) {
        return queries.schedule(clubId);
    }

    // ── 댓글 ──

    /** 글의 댓글 전체 (만든 순, 답글은 부모 밑에) */
    @GetMapping("/clubs/{clubId}/posts/{postId}/comments")
    BoardLists.Comments comments(SceneAuthentication user, @PathVariable UUID clubId, @PathVariable UUID postId) {
        return queries.comments(clubId, user.userId(), postId);
    }

    /** {@code parentId}가 있으면 답글 (한 단계) */
    @PostMapping("/clubs/{clubId}/posts/{postId}/comments")
    ResponseEntity<CommentView> comment(SceneAuthentication user, @PathVariable UUID clubId,
            @PathVariable UUID postId, @Valid @RequestBody CommentRequest body) {
        CommentView created = comments.create(clubId, user.userId(), postId, body.body(), body.parentId());
        return ResponseEntity.created(URI.create("/clubs/" + clubId + "/posts/" + postId + "/comments/"
                + created.commentId())).body(created);
    }

    /** 작성자 · 공지 작성 권한자 */
    @DeleteMapping("/clubs/{clubId}/posts/{postId}/comments/{commentId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void deleteComment(SceneAuthentication user, @PathVariable UUID clubId, @PathVariable UUID postId,
            @PathVariable UUID commentId) {
        comments.delete(clubId, user.userId(), postId, commentId);
    }

    @PutMapping("/clubs/{clubId}/posts/{postId}/comments/{commentId}/like")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void likeComment(SceneAuthentication user, @PathVariable UUID clubId, @PathVariable UUID postId,
            @PathVariable UUID commentId) {
        comments.like(clubId, user.userId(), postId, commentId);
    }

    @DeleteMapping("/clubs/{clubId}/posts/{postId}/comments/{commentId}/like")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void unlikeComment(SceneAuthentication user, @PathVariable UUID clubId, @PathVariable UUID postId,
            @PathVariable UUID commentId) {
        comments.unlike(clubId, user.userId(), postId, commentId);
    }

    // ── 내 글 활동 ──

    /** 이 동아리에 단 내 댓글, 최신순 20개 */
    @GetMapping("/clubs/{clubId}/my-comments")
    BoardLists.MyComments myComments(SceneAuthentication user, @PathVariable UUID clubId,
            @RequestParam(required = false) @Nullable @Size(max = 64) String cursor) {
        return queries.myComments(clubId, user.userId(), cursor);
    }

    /** 지금 활동 부원인 동아리의 글, 글 최신순 20개. {@code clubId}가 있으면 그 동아리만 */
    @GetMapping("/me/posts")
    BoardLists.MyPosts myPosts(SceneAuthentication user, @RequestParam BoardQueryService.MyPostType type,
            @RequestParam(required = false) @Nullable UUID clubId,
            @RequestParam(required = false) @Nullable @Size(max = 64) String cursor) {
        return queries.myPosts(user.userId(), type, clubId, cursor);
    }

    private static @Nullable PostSchedule schedule(@Nullable ScheduleRequest s) {
        return s == null ? null : new PostSchedule(s.allDay(), s.startsAt(), s.endsAt(), s.place());
    }

    // ── 요청 ──

    record BoardSeenRequest(@NotNull UUID postId) {
    }

    /** 글의 카테고리. {@code categoryId}를 비우면 일반 */
    record CategoryRequest(@Nullable UUID categoryId) {
    }

    /** 앞뒤 공백을 지운 뒤 1~10자 */
    record CategoryNameRequest(
            @NotNull @jakarta.validation.constraints.Pattern(regexp = "[^\\p{Cntrl}]{1,10}") @CleanText String name) {

        CategoryNameRequest {
            name = ProfileText.clean(name);
        }
    }

    record CategoryOrderRequest(@NotNull @Size(max = PostCategoryService.LIMIT) List<@NotNull UUID> categoryIds) {
    }

    /** 제목 1~100자 · 본문 1~5000자 (앞뒤 공백을 지운 뒤). 제목에 줄바꿈 같은 제어 문자는 안 됨 */
    record NewPostRequest(@NotNull PostKind kind,
            @NotNull @jakarta.validation.constraints.Pattern(regexp = "[^\\p{Cntrl}]{1,100}") @CleanText String title,
            @NotNull @Size(min = 1, max = 5000) @CleanText String body,
            @Nullable Boolean pinned,
            @Nullable @Valid ScheduleRequest schedule,
            @Nullable @Size(max = 10) @UniqueElements List<@NotNull UUID> photoIds,
            @Nullable CategoryRequest category) {

        NewPostRequest {
            title = ProfileText.clean(title);
            body = ProfileText.clean(body);
        }
    }

    /** {@code photoIds}를 안 보내면 사진은 그대로, 빈 목록이면 모두 뺀다. {@code category}도 안 보내면 그대로 */
    record PostEditRequest(
            @NotNull @jakarta.validation.constraints.Pattern(regexp = "[^\\p{Cntrl}]{1,100}") @CleanText String title,
            @NotNull @Size(min = 1, max = 5000) @CleanText String body,
            @Nullable @Valid ScheduleRequest schedule,
            @Nullable @Size(max = 10) @UniqueElements List<@NotNull UUID> photoIds,
            @Nullable CategoryRequest category) {

        PostEditRequest {
            title = ProfileText.clean(title);
            body = ProfileText.clean(body);
        }
    }

    /**
     * 공지 일정. 끝은 그 시각을 빼고 31일까지. 종일이면 둘 다 서울 0시이고 끝은 마지막 날 다음 날 0시
     * (12/20~12/22 = 12/20T00:00+09:00 ~ 12/23T00:00+09:00)
     */
    record ScheduleRequest(boolean allDay, @NotNull Instant startsAt, @Nullable Instant endsAt,
            @Nullable @Size(max = 50) @CleanText String place) {

        ScheduleRequest {
            place = ProfileText.clean(place);
        }
    }

    /** 1~1000자 */
    record CommentRequest(@NotNull @Size(min = 1, max = 1000) @CleanText String body, @Nullable UUID parentId) {

        CommentRequest {
            body = ProfileText.clean(body);
        }
    }
}
