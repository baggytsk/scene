package scene.event;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.ApplicationEventPublisher;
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
import scene.common.time.SceneTime;
import scene.photo.InMemoryPhotoStorage;
import scene.photo.PhotoFileCleanupJob;
import scene.photo.PhotoKeys;
import scene.photo.PhotoPurpose;
import scene.photo.PhotoService;
import scene.photo.TestImages;
import scene.support.MutableClock;
import scene.support.TestClockConfiguration;
import scene.support.TestTokens;
import scene.support.TruncateTables;
import scene.user.UserStatus;
import scene.user.WithdrawalCompleted;
import scene.user.WithdrawalRequested;

/** 모은 행사 일괄 등록 · 갱신 · 되돌리기 (FN-32). 행사는 모두 지어낸 것 */
@SpringBootTest
@AutoConfigureMockMvc
@Import({TestcontainersConfiguration.class, TestTokens.class, TestClockConfiguration.class,
        InMemoryPhotoStorage.class})
@ExtendWith(MutableClock.Reset.class)
@TruncateTables
class EventImportApiTest {

    static final LocalDate TODAY = SceneTime.date(MutableClock.BASE);
    static final String POST = "https://www.instagram.com/p/";

    @Autowired
    MockMvc mockMvc;
    @Autowired
    JdbcTemplate jdbc;
    @Autowired
    TestTokens testTokens;
    @Autowired
    MutableClock clock;
    @Autowired
    PhotoService photoService;
    @Autowired
    InMemoryPhotoStorage storage;
    @Autowired
    PhotoFileCleanupJob cleanup;
    @Autowired
    ApplicationEventPublisher publisher;
    @Autowired
    TransactionTemplate tx;

    private TestTokens.Login admin;
    private final UUID batch = UUID.randomUUID();

    @BeforeEach
    void setUp() {
        storage.reset();
        admin = admin();
    }

    // ── 표시 ──

    @Test
    void 모은_행사는_주최_이름과_출처를_보이고_모르는_시각은_서울_0시로_둔다() throws Exception {
        Map<String, Object> row = row("가상 배틀", 3, "post1");
        source(row).put("timeKnown", "START_ONLY");
        source(row).put("priceNote", "참가 2만원, 관람 1만원");
        String id = insert(row);
        mockMvc.perform(get("/events/" + id)).andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("PUBLISHED"))
                .andExpect(jsonPath("$.host.nickname").value("가상 크루"))
                .andExpect(jsonPath("$.host.club").doesNotExist())
                .andExpect(jsonPath("$.startsAt").value(at(3, 19)))
                .andExpect(jsonPath("$.endsAt").value(at(4, 0)))
                .andExpect(jsonPath("$.source.url").value(POST + "post1/"))
                .andExpect(jsonPath("$.source.checkedOn").value(TODAY.toString()))
                .andExpect(jsonPath("$.source.priceNote").value("참가 2만원, 관람 1만원"))
                .andExpect(jsonPath("$.source.timeKnown").value("START_ONLY"));

        Map<String, Object> day = row("날짜만 아는 공연", 3, "post2");
        source(day).put("timeKnown", "DATE_ONLY");
        String dayOnly = insert(day);
        mockMvc.perform(get("/events/" + dayOnly))
                .andExpect(jsonPath("$.startsAt").value(at(3, 0))).andExpect(jsonPath("$.endsAt").value(at(4, 0)));

        // 목록에도 출처가 있고, 주최 이름으로 찾는다
        mockMvc.perform(get("/events?from=" + TODAY + "&to=" + TODAY.plusDays(10)))
                .andExpect(jsonPath("$.items.length()").value(2))
                .andExpect(jsonPath("$.items[1].source.url").value(POST + "post1/"))
                .andExpect(jsonPath("$.items[1].host.nickname").value("가상 크루"));
        mockMvc.perform(get("/events/search").param("q", "가상 크루")).andExpect(jsonPath("$.items.length()").value(2));

        // 공유 페이지: 출처 · 가격 글 · 시간 미정 · 요청 메일
        mockMvc.perform(get("/e/" + id))
                .andExpect(content().string(containsString("href=\"" + POST + "post1/\"")))
                .andExpect(content().string(containsString("참가 2만원, 관람 1만원")))
                .andExpect(content().string(containsString("mailto:")));
        mockMvc.perform(get("/e/" + dayOnly)).andExpect(content().string(containsString("시간 미정")))
                .andExpect(content().string(not(containsString("오전 12시"))));
    }

    @Test
    void 클래스와_공연_프로젝트는_첫날부터로_보이고_회원도_고른다() throws Exception {
        Map<String, Object> row = row("가상 하우스 클래스", 3, "class1");
        row.put("kind", "CLASS");
        source(row).put("timeKnown", "START_ONLY");
        String id = insert(row);
        mockMvc.perform(get("/e/" + id)).andExpect(content().string(containsString("오후 7시부터")))
                .andExpect(content().string(containsString("클래스")));
        mockMvc.perform(get("/events?kind=CLASS&from=" + TODAY + "&to=" + TODAY.plusDays(10)))
                .andExpect(jsonPath("$.items.length()").value(1));

        Map<String, Object> member = memberEvent("회원 프로젝트", 3);
        member.put("kind", "PROJECT");
        create(login(), member).andExpect(status().isCreated()).andExpect(jsonPath("$.kind").value("CLASS"))
                .andExpect(jsonPath("$.kinds[0]").value("CLASS"));
    }

    // ── 권한 ──

    @Test
    void 일괄_등록은_서비스_관리자만() throws Exception {
        TestTokens.Login member = login();
        for (MockHttpServletRequestBuilder request : List.of(checkRequest(row("행사", 1, "a")),
                rowRequest(Map.of("importId", batch, "event", row("행사", 1, "a"))),
                get("/admin/events/imports"), delete("/admin/events/imports/" + batch))) {
            authed(request, member).andExpect(status().isForbidden());
        }
        mockMvc.perform(get("/admin/events/imports")).andExpect(status().isUnauthorized());
        // 회원은 모은 행사로 올리거나 바꿀 수 없다
        Map<String, Object> disguised = memberEvent("위장", 2);
        disguised.put("source", new LinkedHashMap<>(source(row("x", 1, "x"))));
        create(member, disguised).andExpect(status().isBadRequest());
        create(admin, disguised).andExpect(status().isBadRequest());
    }

    @Test
    void 지금의_서비스_관리자가_모두_고치고_저장한_날이_확인한_날이_된다() throws Exception {
        String id = insert(row("가상 배틀", 3, "post1"));
        TestTokens.Login other = admin();
        clock.advance(Duration.ofDays(1));
        other = testTokens.again(other, ClientType.APP);
        Map<String, Object> edited = row("가상 배틀 (장소 변경)", 3, "post1");
        source(edited).remove("checkedOn");
        edited.put("placeName", "새 장소");
        edit(other, id, 1, edited).andExpect(status().isOk())
                .andExpect(jsonPath("$.placeName").value("새 장소"))
                .andExpect(jsonPath("$.source.checkedOn").value(TODAY.plusDays(1).toString()));
        // 옛 앱은 출처 칸을 모른다: 그대로 이어 간다
        edited.remove("source");
        edit(other, id, 2, edited).andExpect(status().isOk()).andExpect(jsonPath("$.host.nickname").value("가상 크루"));
        edited.put("applyMethod", "IN_APP");
        edited.remove("externalUrl");
        edit(other, id, 3, edited).andExpect(status().isBadRequest());

        // 서비스 관리자가 아니게 된 사람은 자기가 올린 것도 못 고친다
        admin = testTokens.again(admin, ClientType.APP);
        jdbc.update("DELETE FROM service_admins WHERE user_id = ?", userId(admin));
        edit(admin, id, 3, row("x", 3, "post1")).andExpect(status().isForbidden());
    }

    @Test
    void 관리자가_올린_모은_행사는_그_관리자의_것이_아니다() throws Exception {
        String id = insert(row("가상 배틀", 3, "post1"));
        authed(get("/me/events/hosted"), admin).andExpect(jsonPath("$.items.length()").value(0));

        // 댓글: '주최' 표시도 주최 알림도 없다
        authed(comment(id, "관리자 댓글"), admin).andExpect(status().isCreated())
                .andExpect(jsonPath("$.author.host").value(false));
        authed(comment(id, "질문"), login()).andExpect(status().isCreated());
        assertThat(count("notifications")).isZero();

        // 탈퇴 신청 · 완료(글 모두 지우기)에도 남는다
        long user = userId(admin);
        tx.executeWithoutResult(s -> publisher.publishEvent(new WithdrawalRequested(user, clock.instant())));
        tx.executeWithoutResult(s -> publisher.publishEvent(new WithdrawalCompleted(user, true, clock.instant())));
        mockMvc.perform(get("/events/" + id)).andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("PUBLISHED"))
                .andExpect(jsonPath("$.title").value("가상 배틀"))
                .andExpect(jsonPath("$.host.nickname").value("가상 크루"));
    }

    // ── 미리 보기 ──

    @Test
    void 줄마다_검사하고_한_줄이_틀려도_나머지를_본다() throws Exception {
        Map<String, Object> noTitle = row(" ", 1, "a");
        Map<String, Object> inApp = row("앱 안 신청", 1, "b");
        inApp.put("applyMethod", "IN_APP");
        inApp.remove("externalUrl");
        Map<String, Object> noSource = row("출처 없음", 1, "c");
        noSource.remove("source");
        Map<String, Object> badWord = row("금칙어", 1, "d");
        badWord.put("description", "시발");
        Map<String, Object> late = row("마감이 늦음", 1, "e");
        late.put("externalClosesAt", at(2, 12));
        check(noTitle, inApp, noSource, badWord, late, row("멀쩡한 행사", 1, "f"), row("멀쩡한  행사", 1, "g"),
                row("지난 행사", -2, "h"))
                .andExpect(jsonPath("$.lines[0].state").value("ERROR"))
                .andExpect(jsonPath("$.lines[0].errors[0].field").value("title"))
                .andExpect(jsonPath("$.lines[1].errors[0].field").value("applyMethod"))
                .andExpect(jsonPath("$.lines[2].errors[0].field").value("source"))
                .andExpect(jsonPath("$.lines[3].errors[0].field").value("description"))
                .andExpect(jsonPath("$.lines[4].errors[0].field").value("externalClosesAt"))
                .andExpect(jsonPath("$.lines[5].state").value("NEW"))
                .andExpect(jsonPath("$.lines[6].state").value("ERROR"))
                .andExpect(jsonPath("$.lines[7].state").value("PAST"));
        assertThat(count("events")).isZero();
        apply(Map.of("importId", batch, "event", late)).andExpect(status().isBadRequest());
    }

    @Test
    void 시각을_모르는_행사는_그날이_지나야_지난_행사다() throws Exception {
        Map<String, Object> today = row("오늘 공연", 0, "a");
        source(today).put("timeKnown", "DATE_ONLY");
        check(today).andExpect(jsonPath("$.lines[0].state").value("NEW"));
        Map<String, Object> yesterday = row("어제 공연", -1, "b");
        source(yesterday).put("timeKnown", "DATE_ONLY");
        check(yesterday).andExpect(jsonPath("$.lines[0].state").value("PAST"));
    }

    @Test
    void 다시_넣으면_새_행사와_바뀐_행사와_그대로를_나누고_바뀐_것만_고친다() throws Exception {
        String same = insert(row("그대로", 3, "a"));
        String changed = insert(row("장소가 바뀜", 3, "b"));
        String moved = insert(row("미뤄짐", 3, "c"));
        String renamed = insert(row("옛 이름", 3, "d"));

        Map<String, Object> place = row("장소가 바뀜", 3, "b");
        place.put("placeName", "새 장소");
        Map<String, Object> newSame = row("그대로", 3, "a");
        source(newSame).put("checkedOn", TODAY.plusDays(5).toString());
        ResultActions result = check(newSame, place, row("미뤄짐", 8, "c"), row("새 이름", 3, "d"), row("새 행사", 4, "e"))
                .andExpect(jsonPath("$.lines[0].state").value("SAME"))
                .andExpect(jsonPath("$.lines[0].registeredAt").isNotEmpty())
                .andExpect(jsonPath("$.lines[0].eventId").value(same))
                .andExpect(jsonPath("$.lines[1].state").value("CHANGED"))
                .andExpect(jsonPath("$.lines[1].changes.length()").value(1))
                .andExpect(jsonPath("$.lines[1].changes[0].field").value("placeName"))
                .andExpect(jsonPath("$.lines[1].changes[0].before").value("가상 연습실"))
                .andExpect(jsonPath("$.lines[1].changes[0].after").value("새 장소"))
                .andExpect(jsonPath("$.lines[2].eventId").value(moved))
                .andExpect(jsonPath("$.lines[3].eventId").value(renamed))
                .andExpect(jsonPath("$.lines[4].state").value("NEW"));
        int version = JsonPath.read(result.andReturn().getResponse().getContentAsString(), "$.lines[1].version");

        update(changed, version, place).andExpect(jsonPath("$.outcome").value("UPDATED"));
        mockMvc.perform(get("/events/" + changed)).andExpect(jsonPath("$.placeName").value("새 장소"));
        // 그새 누가 고쳤으면 덮어쓰지 않는다
        update(changed, version, place).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("EVENT_STALE"));
        // 그대로인 행사는 확인한 날만 새로워지고 판은 그대로다
        update(same, 1, newSame).andExpect(jsonPath("$.outcome").value("SAME"));
        authed(get("/events/" + same), admin).andExpect(jsonPath("$.manage.version").value(1))
                .andExpect(jsonPath("$.source.checkedOn").value(TODAY.plusDays(5).toString()));
        assertThat(count("events")).isEqualTo(4);
    }

    @Test
    void 게시물_하나를_함께_쓰는_여러_회차는_서로_다른_행사다() throws Exception {
        String first = insert(row("릴레이 1회", 1, "relay"));
        check(row("릴레이 1회", 1, "relay"), row("릴레이 2회", 8, "relay"))
                .andExpect(jsonPath("$.lines[0].eventId").value(first))
                .andExpect(jsonPath("$.lines[1].state").value("NEW"));
        String second = insert(row("릴레이 2회", 8, "relay"));

        // 첫 회가 끝나 시트에서 빠지고 3회가 생겨도 1회의 날짜가 바뀐 것으로 보지 않는다
        moveTo(3);
        check(row("릴레이 2회", 8, "relay"), row("릴레이 3회", 15, "relay"))
                .andExpect(jsonPath("$.lines[0].eventId").value(second))
                .andExpect(jsonPath("$.lines[1].state").value("NEW"));
        // 이름까지 같은 정기 행사도 끝난 회차와 잇지 않는다
        insert(row("주간 세션", 4, "weekly"));
        moveTo(6);
        check(row("주간 세션", 11, "weekly")).andExpect(jsonPath("$.lines[0].state").value("NEW"));
    }

    @Test
    void 두_번_눌러도_한_건이다() throws Exception {
        insert(row("가상 배틀", 3, "a"));
        apply(Map.of("importId", batch, "event", row("가상 배틀", 3, "a"))).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("EVENT_IMPORT_CHANGED"));
        assertThat(count("events")).isEqualTo(1);
    }

    @Test
    void 회원이_올린_행사와_취소한_행사는_건드리지_않는다() throws Exception {
        String member = JsonPath.read(create(login(), memberEvent("회원 배틀", 3)).andReturn().getResponse()
                .getContentAsString(), "$.eventId");
        String canceled = insert(row("취소한 행사", 3, "b"));
        authed(post("/events/" + canceled + "/cancel"), admin).andExpect(status().isNoContent());

        check(row("회원 배틀", 3, "a"), row("취소한 행사", 3, "b"))
                .andExpect(jsonPath("$.lines[0].state").value("MEMBER"))
                .andExpect(jsonPath("$.lines[0].eventId").doesNotExist())
                .andExpect(jsonPath("$.lines[1].state").value("CANCELED"));
        apply(Map.of("importId", batch, "event", row("회원 배틀", 3, "a"))).andExpect(status().isConflict());
        update(member, 1, row("회원 배틀", 3, "a")).andExpect(status().isConflict());
        update(canceled, 2, row("취소한 행사", 3, "b")).andExpect(status().isConflict());
    }

    // ── 내리기 · 되돌리기 ──

    @Test
    void 하나씩_내린_행사는_골라야만_다시_들어가고_되돌린_묶음은_새_행사로_들어간다() throws Exception {
        String down = insert(row("내려 달라고 한 행사", 3, "a"));
        String wrong = insert(row("잘못 넣은 행사", 3, "b"));
        authed(comment(wrong, "댓글"), login()).andExpect(status().isCreated());
        authed(delete("/events/" + down), admin).andExpect(status().isNoContent());

        authed(get("/admin/events/imports"), admin).andExpect(jsonPath("$.items.length()").value(1))
                .andExpect(jsonPath("$.items[0].total").value(2))
                .andExpect(jsonPath("$.items[0].left").value(1))
                .andExpect(jsonPath("$.items[0].reacted").value(1));
        authed(delete("/admin/events/imports/" + batch), admin).andExpect(status().isNoContent());
        authed(get("/admin/events/imports"), admin).andExpect(jsonPath("$.items.length()").value(0));
        mockMvc.perform(get("/events/" + wrong)).andExpect(status().isNotFound());

        check(row("내려 달라고 한 행사", 3, "a"), row("잘못 넣은 행사", 3, "b"))
                .andExpect(jsonPath("$.lines[0].state").value("TAKEN_DOWN"))
                .andExpect(jsonPath("$.lines[1].state").value("NEW"));
        apply(Map.of("importId", batch, "event", row("내려 달라고 한 행사", 3, "a"))).andExpect(status().isConflict());
        apply(Map.of("importId", batch, "takenDownOk", true, "event", row("내려 달라고 한 행사", 3, "a")))
                .andExpect(status().isOk());
        insert(row("잘못 넣은 행사", 3, "b"));
    }

    @Test
    void 모은_행사를_내리면_포스터_파일이_바로_없어지고_못_지우면_새벽에_다시_한다() throws Exception {
        UUID poster = upload();
        Map<String, Object> row = row("포스터 있는 행사", 3, "a");
        row.put("posterIds", List.of(poster));
        String id = insert(row);
        assertThat(files(poster)).isPositive();
        authed(delete("/events/" + id), admin).andExpect(status().isNoContent());
        assertThat(files(poster)).isZero();
        assertThat(jdbc.queryForObject("SELECT files_deleted_at IS NOT NULL FROM photos", Boolean.class)).isTrue();

        UUID stuck = upload();
        row = row("파일이 남는 행사", 3, "b");
        row.put("posterIds", List.of(stuck));
        String other = insert(row);
        storage.failDelete(PhotoKeys.published(stuck, PhotoKeys.Variant.DISPLAY));
        authed(delete("/events/" + other), admin).andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.code").value("PHOTO_FILES_REMAIN"));
        mockMvc.perform(get("/events/" + other)).andExpect(status().isNotFound());
        storage.failDelete(null);
        cleanup.run();
        assertThat(files(stuck)).isZero();
    }

    @Test
    void 포스터는_없던_행사에만_붙이고_유의사항은_앱에서_적은_것을_남긴다() throws Exception {
        String id = insert(row("가상 배틀", 3, "a"));
        Map<String, Object> edited = row("가상 배틀", 3, "a");
        edited.put("notes", "앱에서 적은 유의사항");
        edit(admin, id, 1, edited).andExpect(status().isOk());
        check(row("가상 배틀", 3, "a")).andExpect(jsonPath("$.lines[0].state").value("SAME"))
                .andExpect(jsonPath("$.lines[0].hasPoster").value(false));

        UUID first = upload();
        Map<String, Object> withPoster = row("가상 배틀", 3, "a");
        withPoster.put("posterIds", List.of(first));
        update(id, 2, withPoster).andExpect(jsonPath("$.outcome").value("UPDATED"));
        withPoster.put("posterIds", List.of(upload()));
        update(id, 3, withPoster).andExpect(jsonPath("$.outcome").value("SAME"));
        mockMvc.perform(get("/events/" + id)).andExpect(jsonPath("$.posters.length()").value(1))
                .andExpect(jsonPath("$.posters[0].photoId").value(first.toString()))
                .andExpect(jsonPath("$.notes").value("앱에서 적은 유의사항"));
    }

    // ── 도우미 ──

    /** 지어낸 행사 한 줄: 서울 19~22시, 외부 신청 */
    private static Map<String, Object> row(String title, int day, String post) {
        Map<String, Object> body = memberEvent(title, day);
        body.put("applyMethod", "EXTERNAL");
        body.put("externalUrl", "https://forms.example.com/" + post);
        body.put("instagramUrl", POST + post + "/");
        Map<String, Object> source = new LinkedHashMap<>();
        source.put("hostName", "가상 크루");
        source.put("checkedOn", TODAY.toString());
        source.put("timeKnown", "FULL");
        body.put("source", source);
        return body;
    }

    private static Map<String, Object> memberEvent(String title, int day) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("kind", "BATTLE");
        body.put("title", title);
        body.put("startsAt", at(day, 19));
        body.put("endsAt", at(day, 22));
        body.put("region", "SEOUL");
        body.put("placeName", "가상 연습실");
        body.put("address", "서울 가상구 어딘가 1");
        body.put("paid", true);
        body.put("applyMethod", "ONSITE");
        return body;
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> source(Map<String, Object> row) {
        return (Map<String, Object>) row.get("source");
    }

    private String insert(Map<String, Object> row) throws Exception {
        return JsonPath.read(apply(Map.of("importId", batch, "event", row)).andExpect(status().isOk())
                .andExpect(jsonPath("$.outcome").value("CREATED")).andReturn().getResponse().getContentAsString(),
                "$.eventId");
    }

    private ResultActions update(String eventId, int version, Map<String, Object> row) throws Exception {
        return apply(Map.of("importId", batch, "eventId", eventId, "version", version, "event", row));
    }

    private ResultActions apply(Map<String, Object> body) throws Exception {
        return authed(rowRequest(body), admin);
    }

    @SafeVarargs
    private ResultActions check(Map<String, Object>... rows) throws Exception {
        return authed(checkRequest(rows), admin).andExpect(status().isOk());
    }

    @SafeVarargs
    private static MockHttpServletRequestBuilder checkRequest(Map<String, Object>... rows) {
        return post("/admin/events/import/check").contentType(MediaType.APPLICATION_JSON)
                .content(EventApiTest.json(Map.of("events", Arrays.asList(rows))));
    }

    private static MockHttpServletRequestBuilder rowRequest(Map<String, Object> body) {
        return post("/admin/events/import/rows").contentType(MediaType.APPLICATION_JSON).content(EventApiTest.json(body));
    }

    private ResultActions create(TestTokens.Login login, Map<String, Object> event) throws Exception {
        return authed(post("/events").contentType(MediaType.APPLICATION_JSON)
                .content(EventApiTest.json(Map.of("event", event))), login);
    }

    private ResultActions edit(TestTokens.Login login, String eventId, int version, Map<String, Object> event)
            throws Exception {
        return authed(put("/events/" + eventId).contentType(MediaType.APPLICATION_JSON)
                .content(EventApiTest.json(Map.of("version", version, "event", event))), login);
    }

    private static MockHttpServletRequestBuilder comment(String eventId, String body) {
        return post("/events/" + eventId + "/comments").contentType(MediaType.APPLICATION_JSON)
                .content("{\"body\":\"" + body + "\"}");
    }

    private UUID upload() {
        return photoService.upload(userId(admin), PhotoPurpose.EVENT, TestImages.jpeg(40, 20));
    }

    private long files(UUID photo) {
        return storage.keys().stream().filter(k -> k.contains(photo.toString())).count();
    }

    private int count(String table) {
        return jdbc.queryForObject("SELECT count(*) FROM " + table, Integer.class);
    }

    private static String at(int days, int hour) {
        return EventApiTest.at(days, hour);
    }

    /** 처음 날에서 {@code days}일 뒤 정오로 */
    private void moveTo(int days) {
        clock.advance(Duration.between(clock.instant(), Instant.parse(at(days, 12))));
        admin = testTokens.again(admin, ClientType.APP);
    }

    private TestTokens.Login admin() {
        TestTokens.Login login = login();
        jdbc.update("INSERT INTO service_admins (user_id) SELECT id FROM users WHERE public_id = ?",
                login.userPublicId());
        return login;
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
}
