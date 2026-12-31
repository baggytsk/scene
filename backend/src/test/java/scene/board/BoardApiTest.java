package scene.board;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.empty;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import scene.TestcontainersConfiguration;
import scene.auth.ClientType;
import scene.common.time.SceneTime;
import scene.support.MutableClock;
import scene.support.TestClockConfiguration;
import scene.support.TestTokens;
import scene.support.TruncateTables;
import scene.user.UserStatus;

/** 동아리 게시판 · 공지 · 일정 (FN-5). 진짜 토큰 · 필터 체인 · DB, 시계는 MutableClock 기준 */
@SpringBootTest
@AutoConfigureMockMvc
@Import({TestcontainersConfiguration.class, TestTokens.class, TestClockConfiguration.class})
@ExtendWith(MutableClock.Reset.class)
@TruncateTables
class BoardApiTest {

    static final LocalDate TODAY = SceneTime.date(MutableClock.BASE);

    @Autowired
    MockMvc mockMvc;

    @Autowired
    JdbcTemplate jdbc;

    @Autowired
    TestTokens testTokens;

    @Autowired
    MutableClock clock;

    // ── 찾기 · 새 글 · 내 활동 ──

    @Test
    void 게시판_찾기는_제목과_본문에서_글자_그대로_찾는다() throws Exception {
        Club c = club();
        String notice = write(c, c.owner, "NOTICE", "연습 안내", "본문");
        authed(put(c.path("/posts/" + notice + "/pin")), c.owner).andExpect(status().isNoContent());
        String body = write(c, c.member, "POST", "제목", "Funk 연습 100% 참석");
        write(c, c.member, "POST", "다른 글", "1000명");
        String gone = write(c, c.member, "POST", "연습 지움", "본문");
        authed(delete(c.path("/posts/" + gone)), c.member).andExpect(status().isNoContent());

        search(c, c.member, "연습").andExpect(jsonPath("$.items[*].postId", contains(body, notice)))
                .andExpect(jsonPath("$.pinned", empty()));
        search(c, c.member, " fUNK ").andExpect(jsonPath("$.items[*].postId", contains(body)));
        search(c, c.member, "0%").andExpect(jsonPath("$.items[*].postId", contains(body)));
        search(c, c.member, "__").andExpect(jsonPath("$.items", empty()));
        authed(get(c.path("/posts")).param("q", "연습").param("kind", "NOTICE"), c.member)
                .andExpect(jsonPath("$.items[*].postId", contains(notice)));
        // 차단한 사람의 자유 글은 찾아도 안 나온다
        TestTokens.Login blocker = c.join("멤버");
        authed(put("/me/blocks/" + c.member.userPublicId()), blocker).andExpect(status().is2xxSuccessful());
        search(c, blocker, "연습").andExpect(jsonPath("$.items[*].postId", contains(notice)));

        expectProblem(search(c, c.member, " 연 "), 400, "VALIDATION_FAILED");
        expectProblem(search(c, c.member, "가".repeat(51)), 400, "VALIDATION_FAILED");
        expectProblem(search(c, login(), "연습"), 403, "FORBIDDEN");
    }

    @Test
    void 새_글은_마지막으로_본_글보다_뒤의_남의_글만_센다() throws Exception {
        Club c = club();
        write(c, c.owner, "POST", "가입 전", "본문");
        clock.advance(Duration.ofMinutes(1));
        TestTokens.Login reader = c.join("멤버");
        jdbc.update("UPDATE club_memberships SET joined_at = ? WHERE user_id = ?", Timestamp.from(clock.instant()),
                userId(reader));
        newPosts(reader, 0);

        clock.advance(Duration.ofMinutes(1));
        String first = write(c, c.member, "POST", "하나", "본문");
        String second = write(c, c.owner, "NOTICE", "둘", "본문");
        write(c, reader, "POST", "내 글", "본문");
        newPosts(reader, 2);
        seen(c, reader, first).andExpect(status().isNoContent());
        newPosts(reader, 1);
        seen(c, reader, second).andExpect(status().isNoContent());
        newPosts(reader, 0);
        // 뒤로 가지 않는다
        seen(c, reader, first).andExpect(status().isNoContent());
        newPosts(reader, 0);

        // 지운 글과 차단한 사람의 자유 글은 세지 않고, 공지는 차단해도 센다
        String gone = write(c, c.owner, "POST", "지울 글", "본문");
        newPosts(reader, 1);
        authed(delete(c.path("/posts/" + gone)), c.owner).andExpect(status().isNoContent());
        newPosts(reader, 0);
        seen(c, reader, gone).andExpect(status().isNoContent());
        authed(put("/me/blocks/" + c.owner.userPublicId()), reader).andExpect(status().is2xxSuccessful());
        write(c, c.owner, "POST", "차단한 사람의 글", "본문");
        newPosts(reader, 0);
        write(c, c.owner, "NOTICE", "차단한 사람의 공지", "본문");
        newPosts(reader, 1);

        // 없는 글 · 다른 동아리의 글 · 남
        Club other = club();
        String theirs = write(other, other.owner, "POST", "남의 글", "본문");
        expectProblem(seen(c, reader, theirs), 404, "POST_NOT_FOUND");
        expectProblem(seen(c, reader, UUID.randomUUID().toString()), 404, "POST_NOT_FOUND");
        expectProblem(seen(c, login(), first), 403, "FORBIDDEN");

        // 백 개까지만 센다
        jdbc.update("INSERT INTO posts (club_id, kind, author_user_id, title, body) "
                + "SELECT p.club_id, 'POST', ?, 'x', 'x' FROM posts p, generate_series(1, 120) WHERE p.public_id = ?::uuid",
                userId(c.member), first);
        newPosts(reader, 100);
    }

    @Test
    void 나갔다_다시_들어오면_그때부터_센다() throws Exception {
        Club c = club();
        TestTokens.Login reader = c.join("멤버");
        seen(c, reader, write(c, c.owner, "POST", "본 글", "본문")).andExpect(status().isNoContent());
        authed(delete(c.path("/members/me")), reader).andExpect(status().isNoContent());
        assertThat(count("SELECT count(*) FROM club_memberships WHERE board_seen_post_id IS NOT NULL")).isZero();

        write(c, c.owner, "POST", "나간 사이", "본문");
        clock.advance(Duration.ofMinutes(1));
        jdbc.update("UPDATE club_memberships SET status = 'PENDING', role_id = NULL, end_reason = NULL, joined_at = NULL, "
                + "applied_at = now() WHERE user_id = ?", userId(reader));
        authed(get("/me/clubs"), reader).andExpect(jsonPath("$.items[0].status").value("PENDING"))
                .andExpect(jsonPath("$.items[0].newPostCount").doesNotExist());
        authed(post(c.path("/applications/" + reader.userPublicId() + "/approve")), c.owner)
                .andExpect(status().is2xxSuccessful());
        newPosts(reader, 0);
        clock.advance(Duration.ofMinutes(1));
        write(c, c.owner, "POST", "다시 온 뒤", "본문");
        newPosts(reader, 1);
    }

    @Test
    void 내_활동의_숫자는_눌렀을_때_나오는_목록과_같다() throws Exception {
        Club c = club();
        Club second = club();
        TestTokens.Login me = c.join("멤버");
        jdbc.update("""
                INSERT INTO club_memberships (club_id, user_id, status, role_id, joined_at)
                SELECT c.id, ?, 'ACTIVE', r.id, now() + interval '1 hour' FROM clubs c
                JOIN club_roles r ON r.club_id = c.id AND r.name = '멤버' WHERE c.public_id = ?::uuid
                """, userId(me), second.id);
        write(c, me, "POST", "내 글", "본문");
        authed(delete(c.path("/posts/" + write(c, me, "POST", "지운 내 글", "본문"))), me);
        String theirs = write(c, c.member, "POST", "남의 글", "본문");
        String removed = write(c, c.owner, "POST", "사라질 글", "본문");
        comment(c, me, theirs, "남을 댓글", null);
        authed(delete(c.path("/posts/" + theirs + "/comments/" + id(comment(c, me, theirs, "지운 댓글", null),
                "$.commentId"))), me).andExpect(status().isNoContent());
        comment(c, me, removed, "지운 글의 댓글", null);
        comment(c, c.owner, theirs, "남의 댓글", null);
        authed(delete(c.path("/posts/" + removed)), c.owner).andExpect(status().isNoContent());
        write(second, me, "POST", "다른 동아리 글", "본문");

        activity(me).andExpect(jsonPath("$.items[*].clubId", contains(second.id, c.id)))
                .andExpect(jsonPath("$.items[1].posts").value(1))
                .andExpect(jsonPath("$.items[1].comments").value(1))
                .andExpect(jsonPath("$.items[1].upcomingReservations").value(0))
                .andExpect(jsonPath("$.items[0].posts").value(1))
                .andExpect(jsonPath("$.items[0].comments").value(0));
        authed(get("/me/posts?type=WRITTEN&clubId=" + c.id), me)
                .andExpect(jsonPath("$.items[*].post.title", contains("내 글")));
        authed(get("/me/posts?type=WRITTEN"), me).andExpect(jsonPath("$.items.length()").value(2));
        authed(get(c.path("/my-comments")), me).andExpect(status().isOk())
                .andExpect(jsonPath("$.items[*].body", contains("남을 댓글")))
                .andExpect(jsonPath("$.items[0].postId").value(theirs))
                .andExpect(jsonPath("$.items[0].postTitle").value("남의 글"));
        expectProblem(authed(get(c.path("/my-comments")), login()), 403, "FORBIDDEN");

        // 차단한 사람의 글에 단 댓글은 글을 열 수 없으므로 둘 다에서 빠진다
        authed(put("/me/blocks/" + c.member.userPublicId()), me).andExpect(status().is2xxSuccessful());
        activity(me).andExpect(jsonPath("$.items[1].comments").value(0));
        authed(get(c.path("/my-comments")), me).andExpect(jsonPath("$.items", empty()));

        authed(delete(c.path("/members/me")), me).andExpect(status().isNoContent());
        activity(me).andExpect(jsonPath("$.items[*].clubId", contains(second.id)));
    }

    @Test
    void 내_댓글은_20개씩_이어진다() throws Exception {
        Club c = club();
        String post = write(c, c.owner, "POST", "글", "본문");
        for (int i = 0; i < 21; i++) {
            comment(c, c.member, post, "댓글" + i, null).andExpect(status().isCreated());
        }
        String page = authed(get(c.path("/my-comments")), c.member).andExpect(jsonPath("$.items.length()").value(20))
                .andExpect(jsonPath("$.items[0].body").value("댓글20")).andReturn().getResponse().getContentAsString();
        authed(get(c.path("/my-comments?cursor=" + JsonPath.read(page, "$.nextCursor"))), c.member)
                .andExpect(jsonPath("$.items[*].body", contains("댓글0")))
                .andExpect(jsonPath("$.nextCursor").doesNotExist());
        activity(c.member).andExpect(jsonPath("$.items[0].comments").value(21));
    }

    private ResultActions search(Club c, TestTokens.Login who, String q) throws Exception {
        return authed(get(c.path("/posts")).param("q", q), who);
    }

    private ResultActions seen(Club c, TestTokens.Login who, String postId) throws Exception {
        return authed(put(c.path("/board-seen")).contentType(MediaType.APPLICATION_JSON)
                .content("{\"postId\":\"" + postId + "\"}"), who);
    }

    private void newPosts(TestTokens.Login who, int expected) throws Exception {
        authed(get("/me/clubs"), who).andExpect(status().isOk())
                .andExpect(jsonPath("$.items[0].newPostCount").value(expected));
    }

    private ResultActions activity(TestTokens.Login who) throws Exception {
        return authed(get("/me/club-activity"), who).andExpect(status().isOk());
    }

    // ── 권한 · 격리 ──

    @Test
    void 부원만_읽고_뷰어는_좋아요만_하며_공지는_공지_권한으로_쓴다() throws Exception {
        Club c = club();
        TestTokens.Login viewer = c.join("뷰어");
        TestTokens.Login noticeOnly = c.joinWithRole("공지담당", "NOTICE_MANAGE");
        String postId = write(c, c.member, "POST", "첫 글", "안녕하세요");

        expectProblem(authed(get(c.path("/posts")), login()), 403, "FORBIDDEN");
        expectProblem(authed(get("/clubs/" + UUID.randomUUID() + "/posts"), c.member), 404, "CLUB_NOT_FOUND");
        authed(get(c.path("/posts")), viewer).andExpect(status().isOk())
                .andExpect(jsonPath("$.items.length()").value(1));

        expectProblem(createPost(c, viewer, postJson("POST", "뷰어 글", "본문", null, null)), 403, "FORBIDDEN");
        authed(put(c.path("/posts/" + postId + "/like")), viewer).andExpect(status().isNoContent());
        authed(put(c.path("/posts/" + postId + "/like")), viewer).andExpect(status().isNoContent());

        // 일반 부원은 공지 못 씀, 공지 권한만 있는 역할은 공지를 쓰지만 일반 글은 못 씀
        expectProblem(createPost(c, c.member, postJson("NOTICE", "공지", "본문", null, null)), 403, "FORBIDDEN");
        createPost(c, noticeOnly, postJson("NOTICE", "공지", "본문", null, null)).andExpect(status().isCreated());
        expectProblem(createPost(c, noticeOnly, postJson("POST", "글", "본문", null, null)), 403, "FORBIDDEN");

        // 다른 동아리의 글 ID는 404
        Club other = club();
        expectProblem(authed(get(other.path("/posts/" + postId)), other.owner), 404, "POST_NOT_FOUND");
        // 일반 글에 일정 · 고정 400
        expectProblem(createPost(c, c.member, postJson("POST", "글", "본문", true, null)), 400, "VALIDATION_FAILED");
        expectProblem(createPost(c, c.member, postJson("POST", "글", "본문", null,
                scheduleJson(false, at(1, 19), null, null))), 400, "VALIDATION_FAILED");
    }

    @Test
    void 목록은_최신순이고_첫_페이지에만_고정_공지가_있으며_수를_센다() throws Exception {
        Club c = club();
        String notice = write(c, c.owner, "NOTICE", "공지", "모임 안내");
        for (int i = 0; i < 20; i++) {
            write(c, c.member, "POST", "글" + i, "본문" + i);
        }
        authed(put(c.path("/posts/" + notice + "/pin")), c.owner).andExpect(status().isNoContent());
        String last = write(c, c.member, "POST", "마지막", "본문".repeat(80));
        authed(put(c.path("/posts/" + last + "/like")), c.owner).andExpect(status().isNoContent());
        comment(c, c.owner, last, "댓글", null);
        String gone = id(comment(c, c.owner, last, "지울 댓글", null), "$.commentId");
        authed(delete(c.path("/posts/" + last + "/comments/" + gone)), c.owner).andExpect(status().isNoContent());

        String page = authed(get(c.path("/posts")), c.member)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items.length()").value(20))
                .andExpect(jsonPath("$.items[0].postId").value(last))
                .andExpect(jsonPath("$.items[0].bodyPreview").value(org.hamcrest.Matchers.hasLength(100)))
                .andExpect(jsonPath("$.items[0].likeCount").value(1))
                .andExpect(jsonPath("$.items[0].likedByMe").value(false))
                .andExpect(jsonPath("$.items[0].commentCount").value(1))
                .andExpect(jsonPath("$.items[0].author.nickname").isNotEmpty())
                .andExpect(jsonPath("$.items[0].author.roleName").value("멤버"))
                .andExpect(jsonPath("$.pinned.length()").value(1))
                .andExpect(jsonPath("$.pinned[0].postId").value(notice))
                .andReturn().getResponse().getContentAsString();
        String cursor = JsonPath.read(page, "$.nextCursor");
        authed(get(c.path("/posts?cursor=" + cursor)), c.member)
                .andExpect(jsonPath("$.items.length()").value(2))
                .andExpect(jsonPath("$.items[1].postId").value(notice))
                .andExpect(jsonPath("$.pinned.length()").value(0))
                .andExpect(jsonPath("$.nextCursor").doesNotExist());
        authed(get(c.path("/posts?kind=NOTICE")), c.member)
                .andExpect(jsonPath("$.items.length()").value(1));
        authed(get(c.path("/posts/" + last)), c.owner)
                .andExpect(jsonPath("$.body").value(org.hamcrest.Matchers.hasLength(160)))
                .andExpect(jsonPath("$.likedByMe").value(true));
    }

    @Test
    void 카테고리는_동아리_관리_권한으로_다섯_개까지_만든다() throws Exception {
        Club c = club();
        expectProblem(createCategory(c, c.member, "연습"), 403, "FORBIDDEN");
        String first = id(createCategory(c, c.owner, " 연습 ").andExpect(status().isCreated())
                .andExpect(jsonPath("$.name").value("연습")), "$.categoryId");
        createCategory(c, c.joinWithRole("관리", "CLUB_MANAGE"), "Crew").andExpect(status().isCreated());
        expectProblem(createCategory(c, c.owner, "crew"), 409, "POST_CATEGORY_NAME_TAKEN");
        expectProblem(createCategory(c, c.owner, "공지"), 409, "POST_CATEGORY_NAME_TAKEN");
        expectProblem(createCategory(c, c.owner, "가".repeat(11)), 400, "VALIDATION_FAILED");
        expectProblem(createCategory(c, c.owner, "시바새끼"), 400, "VALIDATION_FAILED");
        for (String name : List.of("셋", "넷", "다섯")) {
            createCategory(c, c.owner, name).andExpect(status().isCreated());
        }
        expectProblem(createCategory(c, c.owner, "여섯"), 409, "POST_CATEGORY_LIMIT");

        String path = c.path("/post-categories/" + first);
        expectProblem(authed(put(path).contentType(MediaType.APPLICATION_JSON).content("{\"name\":\"새 이름\"}"),
                c.member), 403, "FORBIDDEN");
        authed(put(path).contentType(MediaType.APPLICATION_JSON).content("{\"name\":\"새 이름\"}"), c.owner)
                .andExpect(status().isOk());
        expectProblem(authed(put(path).contentType(MediaType.APPLICATION_JSON).content("{\"name\":\"CREW\"}"),
                c.owner), 409, "POST_CATEGORY_NAME_TAKEN");
        authed(get(c.path("/post-categories")), c.member).andExpect(status().isOk())
                .andExpect(jsonPath("$.items.length()").value(5))
                .andExpect(jsonPath("$.items[0].name").value("새 이름"));
        expectProblem(authed(get(c.path("/post-categories")), login()), 403, "FORBIDDEN");

        // 다른 동아리의 카테고리는 없는 것과 같다
        Club other = club();
        expectProblem(authed(delete(other.path("/post-categories/" + first)), other.owner), 404,
                "POST_CATEGORY_NOT_FOUND");
        expectProblem(createPost(other, other.member, categoryPost("POST", first)), 404, "POST_CATEGORY_NOT_FOUND");
    }

    @Test
    void 카테고리_순서를_통째로_정하고_새로_만든_것은_맨_뒤에_온다() throws Exception {
        Club c = club();
        String a = id(createCategory(c, c.owner, "하나"), "$.categoryId");
        String b = id(createCategory(c, c.owner, "둘"), "$.categoryId");
        String d = id(createCategory(c, c.owner, "셋"), "$.categoryId");

        expectProblem(reorder(c, c.member, d, a, b), 403, "FORBIDDEN");
        reorder(c, c.joinWithRole("관리", "CLUB_MANAGE"), d, a, b).andExpect(status().isOk())
                .andExpect(jsonPath("$.items[*].name").value(org.hamcrest.Matchers.contains("셋", "하나", "둘")))
                .andExpect(jsonPath("$.reorderable").value(true));

        createCategory(c, c.owner, "넷").andExpect(status().isCreated());
        // 순서를 모르는 앞 서버가 만든 행
        jdbc.update("""
                INSERT INTO post_categories (club_id, name)
                SELECT id, '다섯' FROM clubs WHERE public_id = ?::uuid""", c.id);
        expectNames(c, "셋", "하나", "둘", "넷", "다섯");
    }

    @Test
    void 카테고리_순서는_지금_목록과_다르면_바꾸지_않는다() throws Exception {
        Club c = club();
        String a = id(createCategory(c, c.owner, "하나"), "$.categoryId");
        String b = id(createCategory(c, c.owner, "둘"), "$.categoryId");
        Club other = club();
        String theirs = id(createCategory(other, other.owner, "남의 것"), "$.categoryId");

        expectProblem(reorder(c, c.owner, b), 409, "POST_CATEGORIES_CHANGED");
        expectProblem(reorder(c, c.owner, b, b), 409, "POST_CATEGORIES_CHANGED");
        expectProblem(reorder(c, c.owner, b, theirs), 409, "POST_CATEGORIES_CHANGED");
        expectProblem(reorder(c, c.owner, b, a, theirs), 409, "POST_CATEGORIES_CHANGED");
        expectNames(c, "하나", "둘");

        authed(delete(c.path("/post-categories/" + a)), c.owner).andExpect(status().isNoContent());
        expectProblem(reorder(c, c.owner, b, a), 409, "POST_CATEGORIES_CHANGED");
        reorder(c, c.owner, b).andExpect(status().isOk());
    }

    @Test
    void 글을_카테고리로_거르고_카테고리를_지우면_일반이_된다() throws Exception {
        Club c = club();
        String category = id(createCategory(c, c.owner, "연습"), "$.categoryId");
        String notice = write(c, c.owner, "NOTICE", "공지", "모임 안내");
        authed(put(c.path("/posts/" + notice + "/pin")), c.owner).andExpect(status().isNoContent());
        String general = write(c, c.member, "POST", "일반 글", "본문");
        String practice = id(createPost(c, c.member, categoryPost("POST", category)).andExpect(status().isCreated())
                .andExpect(jsonPath("$.category.name").value("연습")), "$.postId");
        expectProblem(createPost(c, c.owner, categoryPost("NOTICE", category)), 400, "VALIDATION_FAILED");

        authed(get(c.path("/posts?categoryId=" + category)), c.member)
                .andExpect(jsonPath("$.items.length()").value(1))
                .andExpect(jsonPath("$.items[0].postId").value(practice))
                .andExpect(jsonPath("$.items[0].category.categoryId").value(category))
                .andExpect(jsonPath("$.pinned.length()").value(0));
        authed(get(c.path("/posts?uncategorized=true")), c.member)
                .andExpect(jsonPath("$.items.length()").value(1))
                .andExpect(jsonPath("$.items[0].postId").value(general))
                .andExpect(jsonPath("$.items[0].category").doesNotExist())
                .andExpect(jsonPath("$.pinned.length()").value(0));
        authed(get(c.path("/posts")), c.member)
                .andExpect(jsonPath("$.items.length()").value(3))
                .andExpect(jsonPath("$.pinned.length()").value(1));

        // 카테고리를 안 보내는 이전 앱이 고치면 그대로, 빈 값을 보내면 일반
        editPractice(c, practice, "").andExpect(status().isOk()).andExpect(jsonPath("$.category.name").value("연습"));
        editPractice(c, practice, ",\"category\":{\"categoryId\":null}").andExpect(status().isOk())
                .andExpect(jsonPath("$.category").doesNotExist());
        editPractice(c, practice, ",\"category\":{\"categoryId\":\"" + category + "\"}").andExpect(status().isOk())
                .andExpect(jsonPath("$.category.name").value("연습"));

        authed(delete(c.path("/post-categories/" + category)), c.owner).andExpect(status().isNoContent());
        authed(get(c.path("/posts/" + practice)), c.member).andExpect(status().isOk())
                .andExpect(jsonPath("$.category").doesNotExist());
        authed(get(c.path("/posts?uncategorized=true")), c.member)
                .andExpect(jsonPath("$.items.length()").value(2));
    }

    @Test
    void 작성자만_고치고_권한자는_남의_글을_지우며_작성자에게_알린다() throws Exception {
        Club c = club();
        String postId = write(c, c.member, "POST", "제목", "본문");

        expectProblem(authed(put(c.path("/posts/" + postId)).contentType(MediaType.APPLICATION_JSON)
                .content(editJson("남이 고침", "본문", null)), c.owner), 403, "FORBIDDEN");
        authed(put(c.path("/posts/" + postId)).contentType(MediaType.APPLICATION_JSON)
                .content(editJson("  고친 제목 ", "새 본문", null)), c.member)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.title").value("고친 제목"))
                .andExpect(jsonPath("$.editedAt").isNotEmpty());

        TestTokens.Login other = c.join("멤버");
        expectProblem(authed(delete(c.path("/posts/" + postId)), other), 403, "FORBIDDEN");
        authed(delete(c.path("/posts/" + postId)), c.owner).andExpect(status().isNoContent());
        assertThat(jdbc.queryForObject("SELECT deleted_by_user_id FROM posts", Long.class))
                .isEqualTo(userId(c.owner));
        expectProblem(authed(get(c.path("/posts/" + postId)), c.member), 404, "POST_NOT_FOUND");
        expectProblem(authed(get(c.path("/posts/" + postId + "/comments")), c.member), 404, "POST_NOT_FOUND");
        assertThat(count("SELECT count(*) FROM notifications WHERE type = 'POST_REMOVED'")).isEqualTo(1);
        // 지운 글 알림은 동아리 게시판으로 간다 (글로 보내면 푸시가 건너뛴다)
        authed(get("/me/notifications"), c.member)
                .andExpect(jsonPath("$.items[0].type").value("POST_REMOVED"))
                .andExpect(jsonPath("$.items[0].target.kind").value("CLUB_BOARD"));

        // 내가 지우면 알림 없음
        String mine = write(c, c.member, "POST", "내 글", "본문");
        authed(delete(c.path("/posts/" + mine)), c.member).andExpect(status().isNoContent());
        assertThat(count("SELECT count(*) FROM notifications WHERE type = 'POST_REMOVED'")).isEqualTo(1);
    }

    @Test
    void 나간_작성자는_이름_없이_보이고_동아리_닉네임을_먼저_쓴다() throws Exception {
        Club c = club();
        TestTokens.Login leaver = c.join("멤버");
        write(c, leaver, "POST", "나갈 사람 글", "본문");
        jdbc.update("UPDATE club_memberships SET nickname = '동아리닉' WHERE user_id = ?", userId(c.member));
        write(c, c.member, "POST", "남는 사람 글", "본문");
        authed(delete(c.path("/members/me")), leaver).andExpect(status().is2xxSuccessful());

        authed(get(c.path("/posts")), c.owner)
                .andExpect(jsonPath("$.items[0].author.nickname").value("동아리닉"))
                .andExpect(jsonPath("$.items[0].author.left").value(false))
                .andExpect(jsonPath("$.items[1].author.left").value(true))
                .andExpect(jsonPath("$.items[1].author.nickname").doesNotExist())
                .andExpect(jsonPath("$.items[1].author.userId").doesNotExist());
        expectProblem(createPost(c, leaver, postJson("POST", "글", "본문", null, null)), 403, "FORBIDDEN");
    }

    // ── 공지 · 고정 ──

    @Test
    void 공지를_올리면_작성자_뺀_부원에게_알리고_고정은_3개까지_멱등이다() throws Exception {
        Club c = club();
        c.join("뷰어");
        String first = write(c, c.owner, "NOTICE", "공지1", "본문");
        // 소유자 빼고 멤버 · 뷰어
        assertThat(count("SELECT count(*) FROM notifications WHERE type = 'NOTICE_POSTED'")).isEqualTo(2);
        authed(get("/me/notifications"), c.member)
                .andExpect(jsonPath("$.items[0].body").value("새 공지: 공지1"))
                .andExpect(jsonPath("$.items[0].target.kind").value("POST"))
                .andExpect(jsonPath("$.items[0].target.postId").value(first));

        String second = write(c, c.owner, "NOTICE", "공지2", "본문");
        String third = id(createPost(c, c.owner, postJson("NOTICE", "공지3", "본문", true, null))
                .andExpect(jsonPath("$.pinned").value(true)), "$.postId");
        authed(put(c.path("/posts/" + first + "/pin")), c.owner).andExpect(status().isNoContent());
        authed(put(c.path("/posts/" + second + "/pin")), c.owner).andExpect(status().isNoContent());
        Instant pinnedAt = jdbc.queryForObject("SELECT pinned_at FROM posts WHERE public_id = ?::uuid",
                java.sql.Timestamp.class, first).toInstant();

        String fourth = write(c, c.owner, "NOTICE", "공지4", "본문");
        expectProblem(authed(put(c.path("/posts/" + fourth + "/pin")), c.owner), 409, "PIN_LIMIT");
        // 쓰면서 고정하다 409면 글 · 알림 모두 없음
        long notices = count("SELECT count(*) FROM notifications");
        expectProblem(createPost(c, c.owner, postJson("NOTICE", "공지5", "본문", true, null)), 409, "PIN_LIMIT");
        assertThat(count("SELECT count(*) FROM posts WHERE title = '공지5'")).isZero();
        assertThat(count("SELECT count(*) FROM notifications")).isEqualTo(notices);
        // 이미 고정한 것을 다시 고정: 그대로
        clock.advance(Duration.ofMinutes(5));
        authed(put(c.path("/posts/" + first + "/pin")), c.owner).andExpect(status().isNoContent());
        assertThat(jdbc.queryForObject("SELECT pinned_at FROM posts WHERE public_id = ?::uuid",
                java.sql.Timestamp.class, first).toInstant()).isEqualTo(pinnedAt);

        String plain = write(c, c.member, "POST", "글", "본문");
        expectProblem(authed(put(c.path("/posts/" + plain + "/pin")), c.owner), 409, "POST_NOT_NOTICE");
        expectProblem(authed(put(c.path("/posts/" + fourth + "/pin")), c.member), 403, "FORBIDDEN");

        // 지우면 풀리고, 풀린 공지를 다시 풀어도 그대로, 지운 공지는 404
        authed(delete(c.path("/posts/" + third)), c.owner).andExpect(status().isNoContent());
        authed(delete(c.path("/posts/" + fourth + "/pin")), c.owner).andExpect(status().isNoContent());
        expectProblem(authed(put(c.path("/posts/" + third + "/pin")), c.owner), 404, "POST_NOT_FOUND");
        authed(put(c.path("/posts/" + fourth + "/pin")), c.owner).andExpect(status().isNoContent());
        assertThat(count("SELECT count(*) FROM posts WHERE pinned_at IS NOT NULL")).isEqualTo(3);
    }

    // ── 일정 ──

    @Test
    void 일정은_끝나면_빠지고_종일은_서울_0시만_받는다() throws Exception {
        Club c = club();
        // 끝 없는 일정: 그날이 지나면 빠짐
        String timed = write(c, c.owner, "NOTICE", "정기 모임", "본문",
                scheduleJson(false, at(1, 19), null, "동아리방"));
        // 종일 2박 3일: 마지막 날 다음 날 0시에 빠짐
        String mt = write(c, c.owner, "NOTICE", "MT", "본문", scheduleJson(true, at(2, 0), at(5, 0), null));
        // 끝 있는 시간 일정
        write(c, c.owner, "NOTICE", "공연", "본문", scheduleJson(false, at(3, 18), at(3, 21), null));

        authed(get(c.path("/schedule")), c.member)
                .andExpect(jsonPath("$.items.length()").value(3))
                .andExpect(jsonPath("$.items[0].postId").value(timed))
                .andExpect(jsonPath("$.items[0].schedule.place").value("동아리방"))
                .andExpect(jsonPath("$.items[1].schedule.allDay").value(true));

        TestTokens.Login reader = moveTo(at(1, 23), c.member);
        authed(get(c.path("/schedule")), reader).andExpect(jsonPath("$.items.length()").value(3));
        reader = moveTo(at(2, 0), reader);
        authed(get(c.path("/schedule")), reader).andExpect(jsonPath("$.items.length()").value(2));
        reader = moveTo(at(3, 21), reader);
        authed(get(c.path("/schedule")), reader)
                .andExpect(jsonPath("$.items.length()").value(1))
                .andExpect(jsonPath("$.items[0].postId").value(mt));
        reader = moveTo(at(5, 0), reader);
        authed(get(c.path("/schedule")), reader).andExpect(jsonPath("$.items.length()").value(0));

        // 종일인데 0시가 아님 · 끝 없음 · 끝이 앞 · 31일 넘음
        TestTokens.Login owner = testTokens.again(c.owner, ClientType.APP);
        for (String bad : List.of(scheduleJson(true, at(6, 1), at(7, 0), null),
                scheduleJson(true, at(6, 0), null, null), scheduleJson(false, at(6, 19), at(6, 18), null),
                scheduleJson(false, at(6, 0), at(38, 0), null))) {
            expectProblem(createPost(c, owner, postJson("NOTICE", "잘못", "본문", null, bad)), 400,
                    "VALIDATION_FAILED");
        }
    }

    @Test
    void 일정을_새로_달거나_바꿀_때만_알리고_떼도_알림함은_열린다() throws Exception {
        Club c = club();
        String notice = write(c, c.owner, "NOTICE", "모임", "본문");
        String a = scheduleJson(false, at(1, 19), null, "A");
        String b = scheduleJson(false, at(2, 19), null, "A");

        edit(c, notice, a);
        assertThat(changed()).isEqualTo(1);
        clock.advance(Duration.ofSeconds(1));
        edit(c, notice, scheduleJson(false, at(1, 19), null, "다른 곳"));
        assertThat(changed()).isEqualTo(1);
        clock.advance(Duration.ofSeconds(1));
        edit(c, notice, b);
        clock.advance(Duration.ofSeconds(1));
        edit(c, notice, a);
        assertThat(changed()).isEqualTo(3);
        clock.advance(Duration.ofSeconds(1));
        edit(c, notice, null);
        assertThat(changed()).isEqualTo(3);

        authed(get("/me/notifications"), c.member)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items[0].body").value("공지 '모임' 일정이 바뀌었어요"));
    }

    // ── 댓글 ──

    @Test
    void 답글은_한_단계이고_지운_부모는_답글이_있을_때만_남는다() throws Exception {
        Club c = club();
        String postId = write(c, c.owner, "POST", "글", "본문");
        String parent = id(comment(c, c.member, postId, "부모", null), "$.commentId");
        String reply = id(comment(c, c.owner, postId, "답글", parent), "$.commentId");
        String lonely = id(comment(c, c.member, postId, "혼자", null), "$.commentId");

        expectProblem(comment(c, c.member, postId, "답글의 답글", reply), 400, "REPLY_DEPTH");
        String otherPost = write(c, c.owner, "POST", "다른 글", "본문");
        expectProblem(comment(c, c.member, otherPost, "다른 글 부모", parent), 404, "COMMENT_NOT_FOUND");

        authed(put(c.path("/posts/" + postId + "/comments/" + reply + "/like")), c.member)
                .andExpect(status().isNoContent());
        expectProblem(authed(delete(c.path("/posts/" + postId + "/comments/" + parent)), c.join("멤버")), 403,
                "FORBIDDEN");
        authed(delete(c.path("/posts/" + postId + "/comments/" + parent)), c.member).andExpect(status().isNoContent());
        authed(delete(c.path("/posts/" + postId + "/comments/" + lonely)), c.owner).andExpect(status().isNoContent());
        expectProblem(comment(c, c.member, postId, "지운 부모", parent), 404, "COMMENT_NOT_FOUND");

        authed(get(c.path("/posts/" + postId + "/comments")), c.member)
                .andExpect(jsonPath("$.items.length()").value(1))
                .andExpect(jsonPath("$.items[0].deleted").value(true))
                .andExpect(jsonPath("$.items[0].body").doesNotExist())
                .andExpect(jsonPath("$.items[0].author").doesNotExist())
                .andExpect(jsonPath("$.items[0].replies[0].body").value("답글"))
                .andExpect(jsonPath("$.items[0].replies[0].likeCount").value(1))
                .andExpect(jsonPath("$.items[0].replies[0].likedByMe").value(true));
        assertThat(jdbc.queryForObject("SELECT deleted_by_user_id FROM post_comments WHERE public_id = ?::uuid",
                Long.class, lonely)).isEqualTo(userId(c.owner));
        // 남이 댓글을 지워도 알림 없음
        assertThat(count("SELECT count(*) FROM notifications WHERE type = 'POST_REMOVED'")).isZero();
    }

    @Test
    void 댓글은_글_작성자에게_답글은_부모_작성자에게_한_번씩_알린다() throws Exception {
        Club c = club();
        TestTokens.Login third = c.join("멤버");
        String postId = write(c, c.owner, "POST", "아주 긴 제목이 스무 글자를 넘어가는 경우를 봅니다", "본문");

        // 내 글에 내 댓글: 알림 없음
        String own = id(comment(c, c.owner, postId, "내 댓글", null), "$.commentId");
        assertThat(count("SELECT count(*) FROM notifications")).isZero();
        // 같은 사람이 같은 초에 두 댓글: 둘 다
        String parent = id(comment(c, c.member, postId, "첫째", null), "$.commentId");
        comment(c, c.member, postId, "둘째", null);
        assertThat(count("SELECT count(*) FROM notifications WHERE type = 'POST_COMMENTED'")).isEqualTo(2);
        authed(get("/me/notifications"), c.owner)
                .andExpect(jsonPath("$.items[0].body").value(
                        org.hamcrest.Matchers.endsWith("'아주 긴 제목이 스무 글자를 넘어가는…'에 댓글을 달았어요")));

        // 남의 댓글에 답글: 부모 작성자 답글 + 글 작성자 댓글
        comment(c, third, postId, "답글", parent);
        assertThat(count("SELECT count(*) FROM notifications WHERE type = 'COMMENT_REPLIED'")).isEqualTo(1);
        assertThat(count("SELECT count(*) FROM notifications WHERE type = 'POST_COMMENTED'")).isEqualTo(3);
        // 글 작성자의 댓글에 답글: 답글 알림 하나만
        comment(c, c.member, postId, "소유자 댓글에 답글", own);
        assertThat(count("SELECT count(*) FROM notifications WHERE type = 'COMMENT_REPLIED'")).isEqualTo(2);
        assertThat(count("SELECT count(*) FROM notifications WHERE type = 'POST_COMMENTED'")).isEqualTo(3);
    }

    // ── 내 글 활동 ──

    @Test
    void 내_글_활동은_지금_부원인_동아리의_살아_있는_글만_보여준다() throws Exception {
        Club c = club();
        Club other = club();
        TestTokens.Login me = c.member;
        other.addMember(me, "멤버");
        String written = write(c, me, "POST", "내가 쓴 글", "본문");
        String liked = write(c, c.owner, "POST", "좋아요한 글", "본문");
        authed(put(c.path("/posts/" + liked + "/like")), me).andExpect(status().isNoContent());
        String commented = write(c, c.owner, "POST", "댓글 단 글", "본문");
        comment(c, me, commented, "댓글", null);
        String removedComment = write(c, c.owner, "POST", "댓글 지운 글", "본문");
        String gone = id(comment(c, me, removedComment, "지울 댓글", null), "$.commentId");
        authed(delete(c.path("/posts/" + removedComment + "/comments/" + gone)), me).andExpect(status().isNoContent());
        String deleted = write(c, me, "POST", "지운 글", "본문");
        authed(delete(c.path("/posts/" + deleted)), me).andExpect(status().isNoContent());
        write(other, me, "POST", "나갈 동아리 글", "본문");

        authed(get("/me/posts?type=WRITTEN"), me)
                .andExpect(jsonPath("$.items.length()").value(2))
                .andExpect(jsonPath("$.items[0].club.name").value(other.name));
        authed(delete(other.path("/members/me")), me).andExpect(status().is2xxSuccessful());
        authed(get("/me/posts?type=WRITTEN"), me)
                .andExpect(jsonPath("$.items.length()").value(1))
                .andExpect(jsonPath("$.items[0].post.postId").value(written))
                .andExpect(jsonPath("$.items[0].club.clubId").value(c.id));
        authed(get("/me/posts?type=LIKED"), me)
                .andExpect(jsonPath("$.items.length()").value(1))
                .andExpect(jsonPath("$.items[0].post.postId").value(liked))
                .andExpect(jsonPath("$.items[0].post.likedByMe").value(true));
        authed(get("/me/posts?type=COMMENTED"), me)
                .andExpect(jsonPath("$.items.length()").value(1))
                .andExpect(jsonPath("$.items[0].post.postId").value(commented));
    }

    @Test
    void 좋아요한_댓글은_지금_볼_수_있는_게시판_댓글만_보여준다() throws Exception {
        Club c = club();
        String postId = write(c, c.owner, "POST", "원글", "본문");
        String liked = id(comment(c, c.owner, postId, "좋아요한 댓글", null), "$.commentId");
        String removed = id(comment(c, c.owner, postId, "지울 댓글", null), "$.commentId");
        authed(put(c.path("/posts/" + postId + "/comments/" + liked + "/like")), c.member)
                .andExpect(status().isNoContent());
        authed(put(c.path("/posts/" + postId + "/comments/" + removed + "/like")), c.member)
                .andExpect(status().isNoContent());
        authed(delete(c.path("/posts/" + postId + "/comments/" + removed)), c.owner)
                .andExpect(status().isNoContent());

        authed(get("/me/liked-comments"), c.member)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items.length()").value(1))
                .andExpect(jsonPath("$.items[0].commentId").value(liked))
                .andExpect(jsonPath("$.items[0].body").value("좋아요한 댓글"))
                .andExpect(jsonPath("$.items[0].kind").value("POST"))
                .andExpect(jsonPath("$.items[0].clubId").value(c.id))
                .andExpect(jsonPath("$.items[0].postId").value(postId))
                .andExpect(jsonPath("$.items[0].postTitle").value("원글"))
                .andExpect(jsonPath("$.items[0].eventId").doesNotExist());
        // 남의 좋아요는 보이지 않는다
        authed(get("/me/liked-comments"), c.owner)
                .andExpect(jsonPath("$.items.length()").value(0));
    }

    // ── 도우미 ──

    private Club club() throws Exception {
        TestTokens.Login owner = login();
        String name = "크루" + UUID.randomUUID().toString().substring(0, 6);
        String location = authed(post("/clubs").contentType(MediaType.APPLICATION_JSON)
                .content("{\"type\":\"CREW\",\"name\":\"" + name + "\",\"region\":\"SEOUL\"}"), owner)
                .andExpect(status().isCreated())
                .andReturn().getResponse().getHeader(HttpHeaders.LOCATION);
        Club club = new Club(location.substring("/clubs/".length()), name, owner);
        club.member = club.join("멤버");
        return club;
    }

    final class Club {
        final String id;
        final String name;
        final TestTokens.Login owner;
        TestTokens.Login member;

        Club(String id, String name, TestTokens.Login owner) {
            this.id = id;
            this.name = name;
            this.owner = owner;
        }

        String path(String rest) {
            return "/clubs/" + id + rest;
        }

        TestTokens.Login join(String roleName) {
            TestTokens.Login login = login();
            addMember(login, roleName);
            return login;
        }

        void addMember(TestTokens.Login login, String roleName) {
            jdbc.update("""
                    INSERT INTO club_memberships (club_id, user_id, status, role_id, joined_at)
                    SELECT c.id, ?, 'ACTIVE', r.id, now() FROM clubs c JOIN club_roles r ON r.club_id = c.id
                    WHERE c.public_id = ?::uuid AND r.name = ?
                    """, userId(login), id, roleName);
        }

        /** 권한 하나만 가진 역할을 만들어 넣는다 */
        TestTokens.Login joinWithRole(String roleName, String permission) {
            jdbc.update("INSERT INTO club_roles (club_id, name) SELECT id, ? FROM clubs WHERE public_id = ?::uuid",
                    roleName, id);
            jdbc.update("""
                    INSERT INTO club_role_permissions (role_id, permission)
                    SELECT r.id, ? FROM club_roles r JOIN clubs c ON c.id = r.club_id
                    WHERE c.public_id = ?::uuid AND r.name = ?
                    """, permission, id, roleName);
            return join(roleName);
        }
    }

    private String write(Club c, TestTokens.Login login, String kind, String title, String body) throws Exception {
        return write(c, login, kind, title, body, null);
    }

    private String write(Club c, TestTokens.Login login, String kind, String title, String body, String schedule)
            throws Exception {
        return id(createPost(c, login, postJson(kind, title, body, null, schedule)).andExpect(status().isCreated()),
                "$.postId");
    }

    private ResultActions createPost(Club c, TestTokens.Login login, String json) throws Exception {
        return authed(post(c.path("/posts")).contentType(MediaType.APPLICATION_JSON).content(json), login);
    }

    private void edit(Club c, String postId, String schedule) throws Exception {
        authed(put(c.path("/posts/" + postId)).contentType(MediaType.APPLICATION_JSON)
                .content(editJson("모임", "본문", schedule)), c.owner).andExpect(status().isOk());
    }

    private ResultActions comment(Club c, TestTokens.Login login, String postId, String body, String parentId)
            throws Exception {
        return authed(post(c.path("/posts/" + postId + "/comments")).contentType(MediaType.APPLICATION_JSON)
                .content("{\"body\":\"" + body + "\"" + (parentId == null ? "" : ",\"parentId\":\"" + parentId + "\"")
                        + "}"), login);
    }

    private ResultActions createCategory(Club c, TestTokens.Login login, String name) throws Exception {
        return authed(post(c.path("/post-categories")).contentType(MediaType.APPLICATION_JSON)
                .content("{\"name\":\"" + name + "\"}"), login);
    }

    private ResultActions reorder(Club c, TestTokens.Login login, String... ids) throws Exception {
        return authed(put(c.path("/post-categories/order")).contentType(MediaType.APPLICATION_JSON)
                .content("{\"categoryIds\":[\"" + String.join("\",\"", ids) + "\"]}"), login);
    }

    private void expectNames(Club c, String... names) throws Exception {
        authed(get(c.path("/post-categories")), c.member).andExpect(status().isOk())
                .andExpect(jsonPath("$.items[*].name").value(org.hamcrest.Matchers.contains(names)));
    }

    private static String categoryPost(String kind, String categoryId) {
        return "{\"kind\":\"" + kind + "\",\"title\":\"연습 글\",\"body\":\"본문\",\"category\":{\"categoryId\":\""
                + categoryId + "\"}}";
    }

    private ResultActions editPractice(Club c, String postId, String extra) throws Exception {
        return authed(put(c.path("/posts/" + postId)).contentType(MediaType.APPLICATION_JSON)
                .content("{\"title\":\"연습 글\",\"body\":\"본문\"" + extra + "}"), c.member);
    }

    private static String postJson(String kind, String title, String body, Boolean pinned, String schedule) {
        return "{\"kind\":\"" + kind + "\",\"title\":\"" + title + "\",\"body\":\"" + body + "\""
                + (pinned == null ? "" : ",\"pinned\":" + pinned)
                + (schedule == null ? "" : ",\"schedule\":" + schedule) + "}";
    }

    private static String editJson(String title, String body, String schedule) {
        return "{\"title\":\"" + title + "\",\"body\":\"" + body + "\""
                + (schedule == null ? "" : ",\"schedule\":" + schedule) + "}";
    }

    private static String scheduleJson(boolean allDay, Instant startsAt, Instant endsAt, String place) {
        return "{\"allDay\":" + allDay + ",\"startsAt\":\"" + startsAt + "\""
                + (endsAt == null ? "" : ",\"endsAt\":\"" + endsAt + "\"")
                + (place == null ? "" : ",\"place\":\"" + place + "\"") + "}";
    }

    /** 시계 기준 날짜에서 {@code days}일 뒤 서울 {@code hour}시 */
    static Instant at(int days, int hour) {
        return SceneTime.startOf(TODAY.plusDays(days)).plusSeconds(hour * 3600L);
    }

    /** 시계를 옮긴다. Access 토큰(30분)이 만료되므로 읽을 사람은 다시 로그인한다 */
    private TestTokens.Login moveTo(Instant at, TestTokens.Login login) {
        clock.advance(Duration.between(clock.instant(), at));
        return testTokens.again(login, ClientType.APP);
    }

    private long changed() {
        return count("SELECT count(*) FROM notifications WHERE type = 'NOTICE_SCHEDULE_CHANGED'");
    }

    private static String id(ResultActions result, String path) throws Exception {
        return JsonPath.read(result.andReturn().getResponse().getContentAsString(), path);
    }

    private long count(String sql) {
        return jdbc.queryForObject(sql, Long.class);
    }

    private TestTokens.Login login() {
        return testTokens.login(UserStatus.ACTIVE, ClientType.APP);
    }

    private long userId(TestTokens.Login login) {
        return jdbc.queryForObject("SELECT id FROM users WHERE public_id = ?", Long.class, login.userPublicId());
    }

    private ResultActions authed(MockHttpServletRequestBuilder request, TestTokens.Login login) throws Exception {
        return mockMvc.perform(request.header(HttpHeaders.AUTHORIZATION, "Bearer " + login.accessToken()));
    }

    private static ResultActions expectProblem(ResultActions result, int status, String code) throws Exception {
        return result.andExpect(status().is(status)).andExpect(jsonPath("$.code").value(code));
    }
}
