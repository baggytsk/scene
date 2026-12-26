package scene.report;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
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
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.util.AopTestUtils;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.transaction.support.TransactionTemplate;
import scene.TestcontainersConfiguration;
import scene.auth.ClientType;
import scene.auth.SocialLoginService;
import scene.notification.Fixtures;
import scene.support.KakaoProofs;
import scene.support.MutableClock;
import scene.support.TestClockConfiguration;
import scene.support.TestTokens;
import scene.support.TruncateTables;
import scene.user.LoginProvider;
import scene.user.UserStatus;
import scene.withdrawal.WithdrawalCompletionJob;

/** 신고 접수 · 처리 · 이용 정지 (FN-7 · FN-51) */
@SpringBootTest
@AutoConfigureMockMvc
@Import({TestcontainersConfiguration.class, TestTokens.class, TestClockConfiguration.class})
@ExtendWith(MutableClock.Reset.class)
@TruncateTables
class ReportApiTest {

    private static final Duration DAY = Duration.ofDays(1);

    @Autowired
    MockMvc mockMvc;
    @Autowired
    JdbcTemplate jdbc;
    @Autowired
    TransactionTemplate tx;
    @Autowired
    TestTokens testTokens;
    @Autowired
    MutableClock clock;
    @Autowired
    SuspensionReleaseJob releases;
    @Autowired
    ReportCleanupJob cleanup;
    @Autowired
    WithdrawalCompletionJob withdrawals;
    @Autowired
    SocialLoginService socialLogin;

    private Fixtures fixtures;
    private Person admin;
    private Person author;
    private Person reader;
    private long club;

    @BeforeEach
    void setUp() {
        fixtures = new Fixtures(jdbc, tx);
        admin = person("서비스담당");
        jdbc.update("INSERT INTO service_admins (user_id) VALUES (?)", admin.id());
        author = person("작성자");
        reader = person("독자");
        club = fixtures.club("크루", person("회장").id());
        fixtures.join(club, author.id());
        fixtures.join(club, reader.id());
    }

    // ── 접수 ──

    @Test
    void 볼_수_있는_것만_한_번_신고하고_관리자에게는_처음_한_번만_알린다() throws Exception {
        long post = writePost(author, "나쁜 제목", "나쁜 본문");
        Person outsider = person("바깥사람");

        problem(report(outsider, "POST", publicId("posts", post), null), 404, "REPORT_TARGET_NOT_FOUND");
        problem(report(author, "POST", publicId("posts", post), null), 409, "REPORT_OWN_CONTENT");
        report(reader, "POST", publicId("posts", post), null).andExpect(status().isCreated());
        problem(report(reader, "POST", publicId("posts", post), null), 409, "ALREADY_REPORTED");
        Person other = person("다른부원");
        fixtures.join(club, other.id());
        report(other, "POST", publicId("posts", post), null).andExpect(status().isCreated());

        assertThat(notified("REPORT_RECEIVED")).containsExactly(admin.id());
        problem(authed(post("/reports").contentType(MediaType.APPLICATION_JSON).content("""
                {"targetType":"USER","targetId":"%s","reason":"OTHER","detail":"  "}""".formatted(author.publicId())),
                reader), 400, "VALIDATION_FAILED");
        authed(get("/me/notifications"), admin).andExpect(jsonPath("$.items[0].target.kind").value("ADMIN_REPORTS"));
    }

    @Test
    void 여섯_가지를_모두_신고하고_지울_수_있다() throws Exception {
        long post = writePost(author, "제목", "본문");
        long comment = jdbc.queryForObject("""
                INSERT INTO post_comments (club_id, post_id, author_user_id, body) VALUES (?, ?, ?, '댓글') RETURNING id
                """, Long.class, club, post, author.id());
        long event = event(author, null);
        long eventComment = jdbc.queryForObject("""
                INSERT INTO event_comments (event_id, author_user_id, body) VALUES (?, ?, '행사댓글') RETURNING id
                """, Long.class, event, author.id());
        jdbc.update("UPDATE clubs SET intro = '나쁜 소개' WHERE id = ?", club);
        jdbc.update("UPDATE users SET bio = '나쁜 소개', nickname_changed_at = now() WHERE id = ?", author.id());
        jdbc.update("UPDATE club_memberships SET nickname = '나쁜별명' WHERE user_id = ?", author.id());
        apply(event, reader, 0);

        remove("POST_COMMENT", publicId("post_comments", comment), "댓글");
        remove("POST", publicId("posts", post), "본문");
        remove("EVENT_COMMENT", publicId("event_comments", eventComment), "행사댓글");
        remove("EVENT", publicId("events", event), "배틀");
        remove("CLUB", publicId("clubs", club), "나쁜 소개");
        remove("USER", author.publicId(), "나쁜별명");

        assertThat(count("SELECT count(*) FROM post_comments WHERE deleted_at IS NOT NULL")).isEqualTo(1);
        assertThat(count("SELECT count(*) FROM posts WHERE deleted_at IS NOT NULL")).isEqualTo(1);
        assertThat(count("SELECT count(*) FROM event_comments WHERE deleted_at IS NOT NULL")).isEqualTo(1);
        assertThat(count("SELECT count(*) FROM events WHERE deleted_at IS NOT NULL")).isEqualTo(1);
        assertThat(notified("EVENT_CANCELED")).containsExactly(reader.id());
        assertThat(count("SELECT count(*) FROM clubs WHERE intro IS NULL AND deleted_at IS NULL")).isEqualTo(1);
        assertThat(text("SELECT nickname FROM users WHERE id = ?", author.id())).matches("회원\\d{8}");
        assertThat(count("SELECT count(*) FROM club_memberships WHERE nickname IS NOT NULL")).isZero();
        // 동아리는 소유자, 나머지는 작성자에게
        assertThat(notified("CONTENT_REMOVED")).hasSize(6);
        // 바로 새 닉네임을 정할 수 있다
        authed(put("/me/profile").contentType(MediaType.APPLICATION_JSON).content("{\"nickname\":\"새이름\"}"), author)
                .andExpect(status().isOk());
        // 지운 행사의 취소도 푸시로 간다 (갈 곳이 비면 푸시를 건너뛴다)
        authed(get("/me/notifications"), reader).andExpect(jsonPath("$.items[0].target.kind").value("NOTIFICATIONS"));
    }

    private void remove(String type, UUID target, String snapshot) throws Exception {
        authed(post("/reports").contentType(MediaType.APPLICATION_JSON).content("""
                {"targetType":"%s","targetId":"%s","reason":"ABUSE"%s}""".formatted(type, target,
                type.equals("USER") ? ",\"clubId\":\"" + publicId("clubs", club) + "\"" : "")), reader)
                .andExpect(status().isCreated());
        String report = pending();
        authed(get("/admin/reports/" + report), admin).andExpect(status().isOk())
                .andExpect(jsonPath("$.entries[0].text").value(containsString(snapshot)))
                .andExpect(jsonPath("$.contentState").value("SAME"))
                .andExpect(jsonPath("$.author.nickname").isNotEmpty());
        resolve(report, true, null).andExpect(status().isNoContent());
    }

    // ── 처리 ──

    @Test
    void 관리자만_보고_신고한_사람은_어디에도_없다() throws Exception {
        long post = writePost(author, "제목", "본문");
        report(reader, "POST", publicId("posts", post), null).andExpect(status().isCreated());
        String report = pending();

        for (MockHttpServletRequestBuilder request : List.of(get("/admin/reports?status=PENDING"),
                get("/admin/reports/" + report), post("/admin/reports/" + report + "/dismiss"),
                delete("/admin/suspensions/" + UUID.randomUUID()))) {
            authed(request, reader).andExpect(status().isForbidden());
        }
        String detail = body(authed(get("/admin/reports/" + report), admin));
        assertThat(detail).doesNotContain(reader.nickname()).doesNotContain(reader.publicId().toString());
        problem(resolve(report, false, null), 400, "VALIDATION_FAILED");
    }

    @Test
    void 작성자가_고치거나_지워도_사본으로_판단하고_같은_대상은_함께_닫힌다() throws Exception {
        long post = writePost(author, "제목", "나쁜 본문");
        Person other = person("다른부원");
        fixtures.join(club, other.id());
        report(reader, "POST", publicId("posts", post), "보기 불편해요").andExpect(status().isCreated());
        report(other, "POST", publicId("posts", post), null).andExpect(status().isCreated());
        String report = pending();
        jdbc.update("UPDATE posts SET body = '착한 본문' WHERE id = ?", post);
        authed(get("/admin/reports/" + report), admin).andExpect(jsonPath("$.contentState").value("CHANGED"));
        authed(delete("/clubs/" + publicId("clubs", club) + "/posts/" + publicId("posts", post)), author)
                .andExpect(status().isNoContent());

        // 같은 대상의 신고는 하나로 센다
        authed(get("/admin/pending-counts"), admin).andExpect(jsonPath("$.reports").value(1));
        authed(get("/admin/reports?status=PENDING"), admin).andExpect(jsonPath("$.items", hasSize(1)))
                .andExpect(jsonPath("$.items[0].count").value(2));
        authed(get("/admin/reports/" + report), admin)
                .andExpect(jsonPath("$.contentState").value("REMOVED"))
                .andExpect(jsonPath("$.entries", hasSize(2)))
                .andExpect(jsonPath("$.entries[0].detail").value("보기 불편해요"))
                .andExpect(jsonPath("$.entries[0].text").value("제목\n나쁜 본문"));
        authed(post("/admin/reports/" + report + "/dismiss"), admin).andExpect(status().isNoContent());

        authed(get("/admin/reports?status=PENDING"), admin).andExpect(jsonPath("$.items", hasSize(0)));
        authed(get("/admin/pending-counts"), admin).andExpect(jsonPath("$.reports").value(0));
        authed(get("/admin/reports?status=DONE"), admin).andExpect(jsonPath("$.items", hasSize(1)))
                .andExpect(jsonPath("$.items[0].status").value("DISMISSED"))
                .andExpect(jsonPath("$.items[0].count").value(2));
        problem(authed(post("/admin/reports/" + report + "/dismiss"), admin), 409, "REPORT_ALREADY_DONE")
                .andExpect(jsonPath("$.handler").value(admin.nickname()));
    }

    @Test
    void 반려한_뒤_내용이_바뀌면_같은_사람이_다시_신고할_수_있다() throws Exception {
        long post = writePost(author, "제목", "본문");
        report(reader, "POST", publicId("posts", post), null).andExpect(status().isCreated());
        authed(post("/admin/reports/" + pending() + "/dismiss"), admin).andExpect(status().isNoContent());
        clock.advance(Duration.ofMinutes(1));

        report(reader, "POST", publicId("posts", post), null).andExpect(status().isCreated());

        assertThat(notified("REPORT_RECEIVED")).hasSize(2);
    }

    @Test
    void 두_관리자가_동시에_처리하면_하나만_된다() throws Exception {
        Person second = person("담당둘");
        jdbc.update("INSERT INTO service_admins (user_id) VALUES (?)", second.id());
        report(reader, "USER", author.publicId(), null).andExpect(status().isCreated());
        String report = pending();
        CountDownLatch start = new CountDownLatch(1);
        try (ExecutorService pool = Executors.newFixedThreadPool(2)) {
            List<Future<Integer>> results = List.of(admin, second).stream().map(who -> pool.submit((Callable<Integer>) () -> {
                start.await();
                return authed(post("/admin/reports/" + report + "/resolve").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"removeContent\":false,\"suspension\":\"DAYS_7\"}"), who)
                        .andReturn().getResponse().getStatus();
            })).toList();
            start.countDown();
            assertThat(List.of(results.get(0).get(), results.get(1).get())).containsExactlyInAnyOrder(204, 409);
        }
        assertThat(count("SELECT count(*) FROM user_suspensions")).isEqualTo(1);
    }

    // ── 정지 ──

    @Test
    void 정지하면_로그아웃되고_시작_전_신청이_취소되며_짧은_정지는_내_행사를_둔다() throws Exception {
        long theirs = event(reader, null);
        apply(theirs, author, 5000);
        long mine = event(author, null);

        suspend(author, "DAYS_7");

        authed(get("/me"), author).andExpect(status().isUnauthorized());
        assertThat(text("SELECT revoke_reason FROM login_sessions WHERE user_id = ?", author.id())).isEqualTo("SUSPENSION");
        assertThat(text("SELECT cancel_reason FROM event_applications WHERE user_id = ?", author.id())).isEqualTo("SUSPENSION");
        assertThat(count("SELECT applied_count FROM event_ticket_types WHERE event_id = ?", theirs)).isZero();
        assertThat(notified("EVENT_APPLICATION_CANCELED")).containsExactly(reader.id());
        assertThat(text("SELECT status FROM events WHERE id = ?", mine)).isEqualTo("PUBLISHED");

        Person again = again(author);
        authed(get("/me"), again).andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("SUSPENDED"))
                .andExpect(jsonPath("$.suspension.reason").value("ABUSE"))
                .andExpect(jsonPath("$.suspension.endsAt").value(clock.instant().plus(DAY.multipliedBy(7)).toString()));
        authed(get("/me/withdrawal"), again).andExpect(status().isOk());
        problem(authed(get("/me/blocks"), again), 403, "ACCOUNT_SUSPENDED");
        problem(report(again, "USER", reader.publicId(), null), 403, "ACCOUNT_SUSPENDED");

        clock.advance(DAY.multipliedBy(7).minusSeconds(1));
        assertThat(releases.releaseAll()).isZero();
        clock.advance(Duration.ofSeconds(1));
        assertThat(releases.releaseAll()).isEqualTo(1);
        assertThat(releases.releaseAll()).isZero();
        authed(get("/me"), again(author)).andExpect(jsonPath("$.status").value("ACTIVE"))
                .andExpect(jsonPath("$.suspension").doesNotExist());
    }

    @Test
    void 영구_정지는_개인_행사를_취소하고_더_긴_정지만_덮어쓰며_관리자가_풀_수_있다() throws Exception {
        long mine = event(author, null);
        long clubEvent = event(author, club);
        apply(mine, reader, 0);
        suspend(author, "DAYS_30");
        clock.advance(Duration.ofMinutes(1));
        problem(trySuspend(author, "DAYS_7"), 409, "ALREADY_SUSPENDED");

        resolve(pending(), false, "PERMANENT").andExpect(status().isNoContent());

        assertThat(text("SELECT status FROM events WHERE id = ?", mine)).isEqualTo("CANCELED");
        assertThat(text("SELECT status FROM events WHERE id = ?", clubEvent)).isEqualTo("PUBLISHED");
        assertThat(notified("EVENT_CANCELED")).containsExactly(reader.id());
        clock.advance(DAY.multipliedBy(400));
        assertThat(releases.releaseAll()).isZero();
        admin = again(admin);
        String done = JsonPath.read(body(authed(get("/admin/reports?status=DONE"), admin)), "$.items[0].reportId");
        String detail = body(authed(get("/admin/reports/" + done), admin)
                .andExpect(jsonPath("$.author.suspensions", hasSize(2)))
                .andExpect(jsonPath("$.author.suspensions[0].fromThisReport").value(true)));
        String suspension = JsonPath.read(detail, "$.author.suspensions[0].suspensionId");
        authed(delete("/admin/suspensions/" + suspension), admin).andExpect(status().isNoContent());
        authed(delete("/admin/suspensions/" + suspension), admin).andExpect(status().isNoContent());
        assertThat(state(author)).isEqualTo("ACTIVE");
    }

    @Test
    void 서비스_관리자는_정지할_수_없고_처리도_되돌려진다() throws Exception {
        report(reader, "USER", admin.publicId(), null).andExpect(status().isCreated());
        problem(resolve(pending(), true, "DAYS_7"), 409, "SERVICE_ADMIN_PROTECTED");
        assertThat(text("SELECT nickname FROM users WHERE id = ?", admin.id())).isEqualTo(admin.nickname());
        assertThat(count("SELECT count(*) FROM reports WHERE status = 'OPEN'")).isEqualTo(1);
    }

    // ── 정지와 탈퇴 ──

    @Test
    void 정지_중에_탈퇴를_신청하고_다시_로그인하면_정지로_돌아온다() throws Exception {
        connect(author, "123");
        suspend(author, "PERMANENT");
        withdraw(again(author));
        assertThat(state(author)).isEqualTo("WITHDRAWAL_PENDING");

        login("123");

        assertThat(state(author)).isEqualTo("SUSPENDED");
    }

    @Test
    void 탈퇴를_기다리는_회원을_정지하면_로그인해도_정지이고_풀리면_활동이다() throws Exception {
        connect(author, "123");
        report(reader, "USER", author.publicId(), null).andExpect(status().isCreated());
        withdraw(author);
        resolve(pending(), false, "DAYS_7").andExpect(status().isNoContent());
        assertThat(state(author)).isEqualTo("WITHDRAWAL_PENDING");

        clock.advance(DAY.multipliedBy(8));
        assertThat(releases.releaseAll()).isEqualTo(1);
        assertThat(state(author)).isEqualTo("WITHDRAWAL_PENDING");
        login("123");
        assertThat(state(author)).isEqualTo("ACTIVE");
    }

    @Test
    void 정지된_소유자가_탈퇴하면_관리자에게_거듭_알리고_끝내_안_바꾸면_가장_오래된_운영진에게_넘긴다() throws Exception {
        long owned = fixtures.club("넘길크루", author.id());
        long solo = fixtures.club("혼자크루", author.id());
        Person older = person("오래된부원");
        fixtures.join(owned, older.id());
        Person manager = person("운영진");
        fixtures.join(owned, manager.id());
        long role = jdbc.queryForObject("INSERT INTO club_roles (club_id, name) VALUES (?, '운영') RETURNING id", Long.class, owned);
        jdbc.update("INSERT INTO club_role_permissions (role_id, permission) VALUES (?, 'CLUB_MANAGE')", role);
        jdbc.update("UPDATE club_memberships SET role_id = ? WHERE club_id = ? AND user_id = ?", role, owned, manager.id());
        suspend(author, "PERMANENT");
        withdraw(again(author));
        assertThat(notified("CLUB_OWNER_WITHDRAWING")).containsExactly(admin.id(), admin.id());

        clock.advance(DAY.multipliedBy(22));
        completeWithdrawals();
        assertThat(notified("CLUB_OWNER_WITHDRAWING")).hasSize(2);
        clock.advance(DAY);
        completeWithdrawals();
        assertThat(notified("CLUB_OWNER_WITHDRAWING")).hasSize(4);
        assertThat(count("SELECT owner_user_id FROM clubs WHERE id = ?", owned)).isEqualTo(author.id());
        clock.advance(DAY.multipliedBy(7));
        completeWithdrawals();

        assertThat(state(author)).isEqualTo("WITHDRAWN");
        assertThat(count("SELECT owner_user_id FROM clubs WHERE id = ?", owned)).isEqualTo(manager.id());
        assertThat(notified("CLUB_OWNER_ASSIGNED")).containsExactly(manager.id());
        assertThat(count("SELECT count(*) FROM clubs WHERE id = ? AND deleted_at IS NOT NULL", solo)).isEqualTo(1);
        assertThat(count("SELECT count(*) FROM user_suspensions")).isZero();
    }

    // ── 보관 기간 ──

    @Test
    void 신고가_열린_채_탈퇴해도_사본으로_처리하고_구십일_뒤_사라진다() throws Exception {
        long post = writePost(author, "제목", "나쁜 본문");
        report(reader, "POST", publicId("posts", post), null).andExpect(status().isCreated());
        authed(post("/me/withdrawal").contentType(MediaType.APPLICATION_JSON).content(
                "{\"deletePosts\":true,\"kakao\":" + KakaoProofs.of(jdbc, author.id(), clock.instant()) + "}"), author)
                .andExpect(status().isOk());
        clock.advance(DAY.multipliedBy(30));
        completeWithdrawals();
        assertThat(state(author)).isEqualTo("WITHDRAWN");

        admin = again(admin);
        String report = pending();
        authed(get("/admin/reports/" + report), admin).andExpect(status().isOk())
                .andExpect(jsonPath("$.entries[0].text").value("제목\n나쁜 본문"))
                .andExpect(jsonPath("$.author.status").value("WITHDRAWN"))
                .andExpect(jsonPath("$.author.nickname").doesNotExist());
        problem(resolve(report, false, "DAYS_7"), 404, "USER_NOT_FOUND");
        authed(post("/admin/reports/" + report + "/dismiss"), admin).andExpect(status().isNoContent());

        clock.advance(DAY.multipliedBy(90).minusSeconds(1));
        assertThat(cleanup.cleanAll()).isZero();
        clock.advance(Duration.ofSeconds(1));
        assertThat(cleanup.cleanAll()).isEqualTo(1);
    }

    @Test
    void 처리하지_않은_신고도_백팔십일이면_지우고_정지는_남는다() throws Exception {
        suspend(author, "PERMANENT");
        report(reader, "USER", author.publicId(), null).andExpect(status().isCreated());
        clock.advance(DAY.multipliedBy(90));
        assertThat(cleanup.cleanAll()).isEqualTo(1);
        assertThat(count("SELECT count(*) FROM user_suspensions WHERE report_id IS NULL")).isEqualTo(1);
        clock.advance(DAY.multipliedBy(90).minusSeconds(1));
        assertThat(cleanup.cleanAll()).isZero();
        clock.advance(Duration.ofSeconds(1));
        assertThat(cleanup.cleanAll()).isEqualTo(1);
    }

    // ── 도우미 ──

    private record Person(TestTokens.Login login, long id, String nickname) {

        UUID publicId() {
            return login.userPublicId();
        }
    }

    private Person person(String nickname) {
        TestTokens.Login login = testTokens.login(UserStatus.ACTIVE, ClientType.APP);
        jdbc.update("UPDATE users SET nickname = ? WHERE public_id = ?", nickname, login.userPublicId());
        return new Person(login, count("SELECT id FROM users WHERE public_id = ?", login.userPublicId()), nickname);
    }

    private Person again(Person p) {
        return new Person(testTokens.again(p.login(), ClientType.APP), p.id(), p.nickname());
    }

    /** 앞 테스트가 남긴 작업 잠금(1분)에 걸리지 않게 잠금 바깥에서 부른다 */
    private void completeWithdrawals() {
        AopTestUtils.<WithdrawalCompletionJob>getTargetObject(withdrawals).run();
    }

    private void suspend(Person who, String length) throws Exception {
        trySuspend(who, length).andExpect(status().isNoContent());
    }

    private ResultActions trySuspend(Person who, String length) throws Exception {
        report(reader, "USER", who.publicId(), null).andExpect(status().isCreated());
        return resolve(pending(), false, length);
    }

    private void withdraw(Person p) throws Exception {
        authed(post("/me/withdrawal").contentType(MediaType.APPLICATION_JSON).content(
                "{\"deletePosts\":false,\"kakao\":" + KakaoProofs.of(jdbc, p.id(), clock.instant()) + "}"), p)
                .andExpect(status().isOk());
    }

    private void connect(Person p, String kakaoUserId) {
        jdbc.update("INSERT INTO login_methods (user_id, provider, provider_user_id) VALUES (?, 'KAKAO', ?)", p.id(), kakaoUserId);
    }

    private void login(String kakaoUserId) {
        assertThat(socialLogin.login(LoginProvider.KAKAO, kakaoUserId, ClientType.APP, false))
                .isInstanceOf(SocialLoginService.Outcome.LoggedIn.class);
    }

    private ResultActions report(Person who, String type, UUID target, String detail) throws Exception {
        return authed(post("/reports").contentType(MediaType.APPLICATION_JSON).content("""
                {"targetType":"%s","targetId":"%s","reason":"ABUSE"%s}""".formatted(type, target,
                detail == null ? "" : ",\"detail\":\"" + detail + "\"")), who);
    }

    private String pending() throws Exception {
        return JsonPath.read(body(authed(get("/admin/reports?status=PENDING"), admin)), "$.items[0].reportId");
    }

    private ResultActions resolve(String report, boolean remove, String suspension) throws Exception {
        return authed(post("/admin/reports/" + report + "/resolve").contentType(MediaType.APPLICATION_JSON)
                .content("{\"removeContent\":" + remove
                        + (suspension == null ? "" : ",\"suspension\":\"" + suspension + "\"") + "}"), admin);
    }

    private long writePost(Person who, String title, String body) {
        return jdbc.queryForObject("""
                INSERT INTO posts (club_id, author_user_id, kind, title, body) VALUES (?, ?, 'POST', ?, ?) RETURNING id
                """, Long.class, club, who.id(), title, body);
    }

    private long event(Person creator, Long host) {
        Instant starts = clock.instant().plus(DAY.multipliedBy(3));
        return jdbc.queryForObject("""
                INSERT INTO events (created_by_user_id, host_club_id, status, kind, title, starts_at, ends_at, region,
                                    place_name, address, paid, apply_method, published_at)
                VALUES (?, ?, 'PUBLISHED', 'BATTLE', '배틀', ?, ?, 'SEOUL', '홀', '서울', true, 'IN_APP', now()) RETURNING id
                """, Long.class, creator.id(), host, Timestamp.from(starts), Timestamp.from(starts.plus(Duration.ofHours(2))));
    }

    private void apply(long event, Person who, int price) {
        long ticket = jdbc.queryForObject("""
                INSERT INTO event_ticket_types (event_id, position, name, price, applied_count) VALUES (?, 0, '일반', ?, 1)
                RETURNING id""", Long.class, event, price);
        jdbc.update("""
                INSERT INTO event_applications (event_id, ticket_type_id, user_id, price, consent_version, applied_at)
                VALUES (?, ?, ?, ?, '1', now())""", event, ticket, who.id(), price);
    }

    private ResultActions authed(MockHttpServletRequestBuilder request, Person p) throws Exception {
        return mockMvc.perform(request.header(HttpHeaders.AUTHORIZATION, "Bearer " + p.login().accessToken()));
    }

    private static ResultActions problem(ResultActions result, int status, String code) throws Exception {
        return result.andExpect(status().is(status)).andExpect(jsonPath("$.code").value(code));
    }

    private static String body(ResultActions result) throws Exception {
        return result.andReturn().getResponse().getContentAsString();
    }

    private String state(Person p) {
        return text("SELECT status FROM users WHERE id = ?", p.id());
    }

    private String text(String sql, Object... args) {
        return jdbc.queryForObject(sql, String.class, args);
    }

    private long count(String sql, Object... args) {
        return jdbc.queryForObject(sql, Long.class, args);
    }

    private UUID publicId(String table, long id) {
        return jdbc.queryForObject("SELECT public_id FROM " + table + " WHERE id = ?", UUID.class, id);
    }

    private List<Long> notified(String type) {
        return jdbc.queryForList("SELECT user_id FROM notifications WHERE type = ? ORDER BY id", Long.class, type);
    }
}
