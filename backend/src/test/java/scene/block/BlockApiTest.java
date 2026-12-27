package scene.block;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.hasSize;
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
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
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
import org.springframework.transaction.support.TransactionTemplate;
import scene.TestcontainersConfiguration;
import scene.auth.ClientType;
import scene.notification.Fixtures;
import scene.support.TestTokens;
import scene.support.TruncateTables;
import scene.user.UserStatus;

/** 차단 (FN-7): A가 B를 차단했을 때 A와 B에게 달라지는 것 */
@SpringBootTest
@AutoConfigureMockMvc
@Import({TestcontainersConfiguration.class, TestTokens.class})
@TruncateTables
class BlockApiTest {

    @Autowired
    MockMvc mockMvc;
    @Autowired
    JdbcTemplate jdbc;
    @Autowired
    TransactionTemplate tx;
    @Autowired
    TestTokens testTokens;

    private TestTokens.Login a;
    private TestTokens.Login b;
    private TestTokens.Login other;
    private long club;
    private String clubPath;

    @BeforeEach
    void setUp() throws Exception {
        Fixtures fixtures = new Fixtures(jdbc, tx);
        a = login();
        b = login();
        other = login();
        club = fixtures.club("크루", id(login()));
        for (TestTokens.Login member : new TestTokens.Login[] {a, b, other}) {
            fixtures.join(club, id(member));
        }
        jdbc.update("INSERT INTO club_role_permissions (role_id, permission) SELECT id, 'POST_WRITE' FROM club_roles");
        jdbc.update("INSERT INTO club_role_permissions (role_id, permission) SELECT id, 'RESERVATION_CREATE' FROM club_roles");
        clubPath = "/clubs/" + publicId("clubs", club);
        authed(put("/me/blocks/" + b.userPublicId()), a).andExpect(status().isNoContent());
    }

    @Test
    void 차단_목록은_멱등이고_나는_차단할_수_없으며_풀면_사라진다() throws Exception {
        authed(put("/me/blocks/" + b.userPublicId()), a).andExpect(status().isNoContent());
        authed(put("/me/blocks/" + a.userPublicId()), a).andExpect(status().isBadRequest());
        problem(authed(put("/me/blocks/" + UUID.randomUUID()), a), 404, "USER_NOT_FOUND");
        authed(get("/me/blocks"), a).andExpect(jsonPath("$.items", hasSize(1)))
                .andExpect(jsonPath("$.items[0].userId").value(b.userPublicId().toString()));
        authed(get("/me/blocks"), b).andExpect(jsonPath("$.items", hasSize(0)));

        authed(delete("/me/blocks/" + b.userPublicId()), a).andExpect(status().isNoContent());

        authed(get("/me/blocks"), a).andExpect(jsonPath("$.items", hasSize(0)));
    }

    @Test
    void 자유_글은_나에게만_안_보이고_공지는_보인다() throws Exception {
        long post = writePost(b, "POST");
        long notice = writePost(b, "NOTICE");
        jdbc.update("INSERT INTO post_likes (club_id, post_id, user_id) VALUES (?, ?, ?)", club, post, id(a));

        authed(get(clubPath + "/posts"), a).andExpect(jsonPath("$.items", hasSize(1)))
                .andExpect(jsonPath("$.items[0].postId").value(publicId("posts", notice).toString()));
        problem(authed(get(path(post)), a), 404, "POST_NOT_FOUND");
        authed(get(path(notice)), a).andExpect(status().isOk());
        authed(get("/me/posts?type=LIKED"), a).andExpect(jsonPath("$.items", hasSize(0)));
        authed(get(clubPath + "/posts"), other).andExpect(jsonPath("$.items", hasSize(2)));
        authed(get(clubPath + "/posts"), b).andExpect(jsonPath("$.items", hasSize(2)));
    }

    @Test
    void 댓글은_빠지고_남의_답글이_있으면_자리만_남으며_수에서도_빠진다() throws Exception {
        long post = writePost(other, "POST");
        long parent = comment(post, b, null);
        comment(post, other, parent);
        comment(post, b, null);

        authed(get(path(post) + "/comments"), a).andExpect(jsonPath("$.items", hasSize(1)))
                .andExpect(jsonPath("$.items[0].blocked").value(true))
                .andExpect(jsonPath("$.items[0].deleted").value(false))
                .andExpect(jsonPath("$.items[0].body").doesNotExist())
                .andExpect(jsonPath("$.items[0].author").doesNotExist())
                .andExpect(jsonPath("$.items[0].replies", hasSize(1)));
        authed(get(path(post)), a).andExpect(jsonPath("$.commentCount").value(1));
        authed(get(path(post) + "/comments"), other).andExpect(jsonPath("$.items", hasSize(2)));
        authed(get(path(post)), other).andExpect(jsonPath("$.commentCount").value(3));
    }

    @Test
    void 차단당한_사람은_내_글과_댓글에_못_쓰지만_공지에는_쓰고_알림은_안_온다() throws Exception {
        long mine = writePost(a, "POST");
        problem(write(path(mine) + "/comments", b, null), 403, "COMMENT_NOT_ALLOWED");
        long theirs = writePost(other, "POST");
        long myComment = comment(theirs, a, null);
        problem(write(path(theirs) + "/comments", b, publicId("post_comments", myComment)), 403, "COMMENT_NOT_ALLOWED");
        long notice = writePost(a, "NOTICE");

        write(path(notice) + "/comments", b, null).andExpect(status().isCreated());
        assertThat(notifiedCount(a)).isZero();
        // 차단은 한쪽에만: 나는 상대 공지에 쓸 수 있고 상대는 알림을 받는다
        long bNotice = writePost(b, "NOTICE");
        write(path(bNotice) + "/comments", a, null).andExpect(status().isCreated());
        assertThat(notifiedCount(b)).isEqualTo(1);
    }

    @Test
    void 행사_댓글도_같고_내_개인_행사에는_못_쓴다() throws Exception {
        long mine = event(a);
        problem(write(eventPath(mine) + "/comments", b, null), 403, "COMMENT_NOT_ALLOWED");
        long theirs = event(other);
        write(eventPath(theirs) + "/comments", b, null).andExpect(status().isCreated());

        authed(get(eventPath(theirs) + "/comments"), a).andExpect(jsonPath("$.items", hasSize(0)));
        authed(get(eventPath(theirs)), a).andExpect(status().isOk()).andExpect(jsonPath("$.commentCount").value(0));
        mockMvc.perform(get(eventPath(theirs))).andExpect(jsonPath("$.commentCount").value(1));
        write(eventPath(theirs) + "/comments", a, null).andExpect(status().isCreated());
        long myComment = jdbc.queryForObject("SELECT id FROM event_comments WHERE author_user_id = ?", Long.class, id(a));
        problem(write(eventPath(theirs) + "/comments", b, publicId("event_comments", myComment)), 403,
                "COMMENT_NOT_ALLOWED");
    }

    @Test
    void 예약에_함께하는_사람으로_넣을_수_없고_부원_목록에는_그대로_보인다() throws Exception {
        long resource = new Fixtures(jdbc, tx).resource(club, "연습실");
        authed(get(clubPath + "/members"), b).andExpect(jsonPath("$.items", hasSize(4)));
        authed(get(clubPath + "/members?invitable=true"), b).andExpect(jsonPath("$.items", hasSize(3)));
        authed(get(clubPath + "/members?invitable=true"), a).andExpect(jsonPath("$.items", hasSize(4)));

        Instant starts = Instant.now().plus(Duration.ofDays(1)).truncatedTo(ChronoUnit.HOURS);
        String body = """
                {"resourceId":"%s","startsAt":"%s","endsAt":"%s","participantIds":["%s"]}""";
        problem(authed(post(clubPath + "/reservations").contentType(MediaType.APPLICATION_JSON)
                .content(body.formatted(publicId("resources", resource), starts, starts.plus(Duration.ofHours(1)),
                        a.userPublicId())), b), 404, "MEMBER_NOT_FOUND");
        authed(post(clubPath + "/reservations").contentType(MediaType.APPLICATION_JSON)
                .content(body.formatted(publicId("resources", resource), starts, starts.plus(Duration.ofHours(1)),
                        other.userPublicId())), b).andExpect(status().isCreated());
    }

    /** 대리 예약, 담당자 바꾸기, 정기 예약의 담당자. 이미 담당자인 사람은 그대로 둔다 */
    @Test
    void 나를_차단한_사람은_담당자로_정할_수_없다() throws Exception {
        String space = publicId("resources", new Fixtures(jdbc, tx).resource(club, "연습실")).toString();
        jdbc.update("INSERT INTO club_role_permissions (role_id, permission) SELECT id, 'RESERVATION_APPROVE' FROM club_roles");
        Instant starts = Instant.now().plus(Duration.ofDays(1)).truncatedTo(ChronoUnit.HOURS);
        String body = "{\"resourceId\":\"%s\",\"startsAt\":\"%s\",\"endsAt\":\"%s\",\"ownerId\":\"%s\"}";
        String reservations = clubPath + "/reservations";
        problem(send(post(reservations), body.formatted(space, starts, starts.plus(Duration.ofHours(1)), a.userPublicId()), b),
                404, "MEMBER_NOT_FOUND");
        String made = JsonPath.read(send(post(reservations),
                body.formatted(space, starts, starts.plus(Duration.ofHours(1)), other.userPublicId()), b)
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString(), "$.reservationId");

        String owner = reservations + "/" + made + "/owner";
        String to = "{\"userId\":\"%s\"}";
        problem(send(put(owner), to.formatted(a.userPublicId()), b), 404, "MEMBER_NOT_FOUND");
        // 차단하지 않은 다른 운영진은 정할 수 있고, 이미 담당자면 나에게도 그대로 된다
        send(put(owner), to.formatted(a.userPublicId()), other).andExpect(status().isOk());
        send(put(owner), to.formatted(a.userPublicId()), b).andExpect(status().isOk());

        LocalDate from = LocalDate.now(ZoneId.of("Asia/Seoul")).plusDays(2);
        String rule = "\"name\":\"정기 연습\",\"weekday\":" + from.getDayOfWeek().getValue()
                + ",\"startHour\":%d,\"endHour\":%d,\"endsOn\":\"" + from.plusDays(7) + "\",\"ownerId\":\"%s\"}";
        String create = "{\"resourceId\":\"" + space + "\",\"startsOn\":\"" + from + "\"," + rule;
        String recurring = clubPath + "/recurring-reservations";
        problem(send(post(recurring), create.formatted(10, 11, a.userPublicId()), b), 404, "MEMBER_NOT_FOUND");
        String mine = JsonPath.read(send(post(recurring), create.formatted(10, 11, b.userPublicId()), b)
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString(), "$.recurrenceId");
        problem(send(put(recurring + "/" + mine), "{" + rule.formatted(10, 11, a.userPublicId()), b), 404,
                "MEMBER_NOT_FOUND");
        String theirs = JsonPath.read(send(post(recurring), create.formatted(13, 14, a.userPublicId()), other)
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString(), "$.recurrenceId");
        send(put(recurring + "/" + theirs), "{" + rule.formatted(13, 14, a.userPublicId()), b).andExpect(status().isOk());
    }

    // ── 도우미 ──

    private ResultActions send(MockHttpServletRequestBuilder request, String body, TestTokens.Login login)
            throws Exception {
        return authed(request.contentType(MediaType.APPLICATION_JSON).content(body), login);
    }

    private TestTokens.Login login() {
        return testTokens.login(UserStatus.ACTIVE, ClientType.APP);
    }

    private long id(TestTokens.Login login) {
        return jdbc.queryForObject("SELECT id FROM users WHERE public_id = ?", Long.class, login.userPublicId());
    }

    private UUID publicId(String table, long id) {
        return jdbc.queryForObject("SELECT public_id FROM " + table + " WHERE id = ?", UUID.class, id);
    }

    private String path(long post) {
        return clubPath + "/posts/" + publicId("posts", post);
    }

    private String eventPath(long event) {
        return "/events/" + publicId("events", event);
    }

    private long writePost(TestTokens.Login who, String kind) {
        return jdbc.queryForObject("INSERT INTO posts (club_id, author_user_id, kind, title, body) "
                + "VALUES (?, ?, ?, '제목', '본문') RETURNING id", Long.class, club, id(who), kind);
    }

    private long comment(long post, TestTokens.Login who, Long parent) {
        return jdbc.queryForObject("INSERT INTO post_comments (club_id, post_id, author_user_id, parent_comment_id, body) "
                + "VALUES (?, ?, ?, ?, '댓글') RETURNING id", Long.class, club, post, id(who), parent);
    }

    private long event(TestTokens.Login who) {
        Instant starts = Instant.now().plus(Duration.ofDays(3));
        return jdbc.queryForObject("""
                INSERT INTO events (created_by_user_id, status, kind, title, starts_at, ends_at, region, place_name,
                                    address, paid, apply_method, published_at)
                VALUES (?, 'PUBLISHED', 'BATTLE', '배틀', ?, ?, 'SEOUL', '홀', '서울', false, 'ONSITE', now()) RETURNING id
                """, Long.class, id(who), Timestamp.from(starts), Timestamp.from(starts.plus(Duration.ofHours(2))));
    }

    private ResultActions write(String path, TestTokens.Login who, UUID parent) throws Exception {
        return authed(post(path).contentType(MediaType.APPLICATION_JSON)
                .content("{\"body\":\"댓글\"" + (parent == null ? "" : ",\"parentId\":\"" + parent + "\"") + "}"), who);
    }

    private long notifiedCount(TestTokens.Login who) {
        return jdbc.queryForObject("SELECT count(*) FROM notifications WHERE user_id = ?", Long.class, id(who));
    }

    private ResultActions authed(MockHttpServletRequestBuilder request, TestTokens.Login login) throws Exception {
        return mockMvc.perform(request.header(HttpHeaders.AUTHORIZATION, "Bearer " + login.accessToken()));
    }

    private static ResultActions problem(ResultActions result, int status, String code) throws Exception {
        return result.andExpect(status().is(status)).andExpect(jsonPath("$.code").value(code));
    }
}
