package scene.event;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.containsInAnyOrder;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
import com.nimbusds.jose.crypto.RSASSAVerifier;
import com.nimbusds.jwt.SignedJWT;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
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
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import scene.TestcontainersConfiguration;
import scene.auth.ClientType;
import scene.common.time.SceneTime;
import scene.photo.InMemoryPhotoStorage;
import scene.photo.TestImages;
import scene.support.MutableClock;
import scene.support.TestClockConfiguration;
import scene.support.TestTokens;
import scene.support.TruncateTables;
import scene.user.UserStatus;

/** 행사 시트 자동 반영 (FN-32). 구글은 흉내, 행사는 모두 지어낸 것 */
@SpringBootTest
@AutoConfigureMockMvc
@Import({TestcontainersConfiguration.class, TestTokens.class, TestClockConfiguration.class,
        InMemoryPhotoStorage.class})
@ExtendWith(MutableClock.Reset.class)
@TruncateTables
class EventSheetApiTest {

    static final FakeGoogle GOOGLE = new FakeGoogle();
    static final LocalDate TODAY = SceneTime.date(MutableClock.BASE);
    static final String POST = "https://www.instagram.com/p/";
    private static final int JUDGMENT = 0;
    private static final int MEMO = 12;
    private static final int POSTER = 14;
    private static final int REGISTERED = 15;

    @DynamicPropertySource
    static void google(DynamicPropertyRegistry registry) {
        registry.add("scene.google.client-email", () -> "robot@example.com");
        registry.add("scene.google.private-key", GOOGLE::privateKey);
        registry.add("scene.google.sheet-id", () -> "sheet-1");
        registry.add("scene.google.poster-folder-id", () -> FakeGoogle.FOLDER);
        registry.add("scene.google.base-url", GOOGLE::url);
    }

    @Autowired
    MockMvc mockMvc;
    @Autowired
    JdbcTemplate jdbc;
    @Autowired
    TestTokens testTokens;
    @Autowired
    MutableClock clock;
    @Autowired
    InMemoryPhotoStorage storage;

    private TestTokens.Login admin;
    private final UUID batch = UUID.randomUUID();

    @BeforeEach
    void setUp() {
        storage.reset();
        GOOGLE.reset();
        admin = login();
        jdbc.update("INSERT INTO service_admins (user_id) SELECT id FROM users WHERE public_id = ?",
                admin.userPublicId());
    }

    // ── 불러오기 ──

    @Test
    void 시트의_등록_예정과_등록_완료만_읽고_메모는_달라고도_주지도_않는다() throws Exception {
        add("등록 예정", "가상 배틀", 3, "a");
        GOOGLE.put(2, MEMO, "비밀 메모");
        add("등록 안 함", "안 넣을 행사", 3, "b");
        int broken = add("등록 완료", "유형이 틀린 행사", 3, "c");
        GOOGLE.put(broken, EventSheet.KIND, "기타");
        add("판단 대기", "아직 안 본 행사", 3, "d");
        add("공지 대기", "공지를 기다리는 행사", 3, "e");
        add("검수 완료", "검수만 끝난 행사", 3, "f");
        String body = load().andExpect(jsonPath("$.events.length()").value(1))
                .andExpect(jsonPath("$.events[0].row").value(2))
                .andExpect(jsonPath("$.events[0].done").value(false))
                .andExpect(jsonPath("$.events[0].event.title").value("가상 배틀"))
                .andExpect(jsonPath("$.events[0].event.kinds").value(contains("BATTLE", "PARTY")))
                .andExpect(jsonPath("$.events[0].event.startsAt").value(EventApiTest.at(3, 19)))
                .andExpect(jsonPath("$.events[0].event.source.hostName").value("가상 크루, 가상 동아리"))
                .andExpect(jsonPath("$.rejected.length()").value(1))
                .andExpect(jsonPath("$.rejected[0].row").value(4))
                .andExpect(jsonPath("$.rejected[0].reason").value("유형 기타"))
                .andReturn().getResponse().getContentAsString();
        assertThat(body).doesNotContain("메모");
        String read = GOOGLE.requests.stream().filter(r -> r.contains("ranges=")).findFirst().orElseThrow();
        assertThat(read).contains("!A1:A", "!C1:H", "!J1:L", "!N1:AD").doesNotContain("userEnteredValue");

        SignedJWT jwt = SignedJWT.parse(GOOGLE.assertion);
        assertThat(jwt.verify(new RSASSAVerifier(GOOGLE.publicKey()))).isTrue();
        assertThat(jwt.getJWTClaimsSet().getIssuer()).isEqualTo("robot@example.com");
        // 토큰은 다시 쓴다
        load();
        assertThat(GOOGLE.requests.stream().filter(r -> r.contains("/token"))).hasSizeLessThanOrEqualTo(1);
    }

    @Test
    void 칸_순서가_바뀌거나_읽을_행사가_없거나_너무_많으면_멈춘다() throws Exception {
        authed(get("/admin/events/import/sheet"), admin).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("EVENT_SHEET_EMPTY"));
        for (int i = 0; i < 201; i++) {
            add("등록 예정", "행사 " + i, 3, "p" + i);
        }
        authed(get("/admin/events/import/sheet"), admin).andExpect(jsonPath("$.code").value("EVENT_SHEET_TOO_MANY"));
        GOOGLE.header("등록 판단", "행사명", "구분");
        authed(get("/admin/events/import/sheet"), admin).andExpect(jsonPath("$.code").value("EVENT_SHEET_LAYOUT"));
    }

    @Test
    void 구글이_거절하거나_장애면_까닭을_나눠_알린다() throws Exception {
        add("등록 예정", "가상 배틀", 3, "a");
        for (var expected : Map.of(403, "EVENT_SHEET_NO_ACCESS", 404, "EVENT_SHEET_NO_ACCESS", 429, "EVENT_SHEET_UNAVAILABLE",
                500, "EVENT_SHEET_UNAVAILABLE", 400, "EVENT_SHEET_LAYOUT").entrySet()) {
            GOOGLE.fail("/v4/", expected.getKey());
            authed(get("/admin/events/import/sheet"), admin).andExpect(jsonPath("$.code").value(expected.getValue()));
        }
        // 접근 토큰이 무효가 되면 다음에 새로 받는다
        GOOGLE.fail("/v4/", 401);
        authed(get("/admin/events/import/sheet"), admin).andExpect(jsonPath("$.code").value("EVENT_SHEET_OFF"));
        GOOGLE.fail("/token", 400);
        authed(get("/admin/events/import/sheet"), admin).andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.code").value("EVENT_SHEET_OFF"));
        GOOGLE.failPath = null;
        load();
    }

    @Test
    void 일반_회원은_쓸_수_없다() throws Exception {
        TestTokens.Login member = login();
        authed(get("/admin/events/import/sheet"), member).andExpect(status().isForbidden());
        authed(json(post("/admin/events/import/posters"), Map.of("fileId", "x")), member).andExpect(status().isForbidden());
        authed(json(post("/admin/events/import/sheet/results"), Map.of("events", List.of(Map.of("title", "가")))), member)
                .andExpect(status().isForbidden());
        assertThat(GOOGLE.requests).isEmpty();
    }

    @Test
    void 시트에서_빠진_행사를_까닭과_함께_보인다() throws Exception {
        int kept = add("등록 예정", "남은 행사", 5, "a");
        int refused = add("등록 예정", "안 하기로 한 행사", 5, "b");
        int gone = add("등록 예정", "지운 행사", 5, "c");
        add("등록 예정", "곧 끝나는 행사", 1, "d");
        int broken = add("등록 예정", "고치다 만 행사", 5, "e");
        add("등록 예정", "취소한 행사", 5, "f");
        int stale = add("등록 예정", "다시 볼 행사", 5, "g");
        syncAll();
        load().andExpect(jsonPath("$.missing.length()").value(0));

        clock.advance(Duration.ofDays(3));
        admin = testTokens.again(admin, ClientType.APP);
        String canceled = eventId("취소한 행사");
        authed(post("/events/" + canceled + "/cancel"), admin).andExpect(status().isNoContent());
        GOOGLE.put(refused, JUDGMENT, "등록 안 함");
        GOOGLE.put(stale, JUDGMENT, "최신화 필요");
        GOOGLE.put(broken, EventSheet.WHEN, "미정");
        GOOGLE.rows.removeIf(r -> List.of("취소한 행사", "곧 끝나는 행사").contains(String.valueOf(r.get(EventSheet.TITLE).value())));
        GOOGLE.rows.remove(gone - 1);
        load().andExpect(jsonPath("$.missing.length()").value(2))
                .andExpect(jsonPath("$.missing[?(@.title == '안 하기로 한 행사')].judgment").value("등록 안 함"))
                .andExpect(jsonPath("$.missing[?(@.title == '지운 행사')].eventId").value(eventId("지운 행사")))
                .andExpect(jsonPath("$.missing[?(@.title == '지운 행사')].judgment").value(contains((Object) null)));
        assertThat(GOOGLE.value(kept, EventSheet.TITLE)).isEqualTo("남은 행사");
    }

    @Test
    void 시트의_칸이_상세와_목록에_나온다() throws Exception {
        add("등록 예정", "가상 배틀", 3, "a");
        syncAll();
        String details = "$.source.details.";
        mockMvc.perform(get("/events/" + eventId("가상 배틀"))).andExpect(status().isOk())
                .andExpect(jsonPath("$.kind").value("BATTLE"))
                .andExpect(jsonPath("$.kinds").value(contains("BATTLE", "PARTY")))
                .andExpect(jsonPath("$.lineup").value("JUDGE: 가상 저지\nDJ: 가상 디제이"))
                .andExpect(jsonPath(details + "hosts[*].name").value(contains("가상 크루", "가상 동아리")))
                .andExpect(jsonPath(details + "hosts[*].url").value(contains("https://www.instagram.com/crew.virtual/", null)))
                .andExpect(jsonPath(details + "prices[1].amount").value("5,000원"))
                .andExpect(jsonPath(details + "links[0].label").value("구글폼"))
                .andExpect(jsonPath(details + "closesNote").value("입금순 마감"))
                .andExpect(jsonPath(details + "account").value("crew.virtual"));
        // 올장르 행사는 어느 장르로 찾아도 나온다. 카드에는 카드에 쓰는 칸만
        for (String query : List.of("genre=WAACKING", "kinds=PARTY", "kind=BATTLE")) {
            mockMvc.perform(get("/events?from=" + TODAY + "&to=" + TODAY.plusDays(7) + "&" + query))
                    .andExpect(jsonPath("$.items.length()").value(1))
                    .andExpect(jsonPath("$.items[0].source.details.format").value("올장르 1on1 배틀"))
                    .andExpect(jsonPath("$.items[0].source.details.earlyBirdOn").value(TODAY.plusDays(1).toString()))
                    .andExpect(jsonPath("$.items[0].source.details.prices.length()").value(0));
        }
        mockMvc.perform(get("/events?from=" + TODAY + "&to=" + TODAY.plusDays(7) + "&kinds=CLASS"))
                .andExpect(jsonPath("$.items.length()").value(0));
    }

    @Test
    void 원데이_근거가_있는_수업만_목록과_상세에_표시한다() throws Exception {
        clazz("원데이 수업", "a", Map.of(EventSheet.PRICE, "수강료 | 원데이 | 40,000원"));
        clazz("글로 적은 수업", "b", Map.of(EventSheet.INFO, "[신청]\n- 원데이 가능 합니다"));
        clazz("쿠폰은 안 되는 수업", "c", Map.of(EventSheet.INFO, "- 원데이 쿠폰은 불가능"));
        clazz("마감된 수업", "d", Map.of(EventSheet.PRICE, "수강료 | 원데이 | 40,000원", EventSheet.DEADLINE, "신청 마감"));
        clazz("구경만 하는 수업", "e", Map.of(EventSheet.PRICE, "수강료 | 원데이 | 40,000원", EventSheet.APPLY_VIA, "신청 없음"));
        clazz("신청 시작 전 수업", "f", Map.of(EventSheet.PRICE, "수강료 | 원데이 | 40,000원",
                EventSheet.OPENS, TODAY.plusDays(1).toString()));
        syncAll();

        mockMvc.perform(get("/events?from=" + TODAY + "&to=" + TODAY.plusDays(7)))
                .andExpect(jsonPath("$.items.length()").value(6))
                // 카드가 '수시 신청'으로 잘못 보이지 않게 신청 방식과 시작일도 준다
                .andExpect(jsonPath("$.items[?(@.title == '구경만 하는 수업')].source.details.applyVia[0]").value("신청 없음"))
                .andExpect(jsonPath("$.items[?(@.title == '신청 시작 전 수업')].source.details.opensOn")
                        .value(TODAY.plusDays(1).toString()))
                .andExpect(jsonPath("$.items[?(@.oneDay == true)].title").value(containsInAnyOrder("원데이 수업", "글로 적은 수업")));
        for (String title : List.of("원데이 수업", "글로 적은 수업", "쿠폰은 안 되는 수업", "마감된 수업", "구경만 하는 수업",
                "신청 시작 전 수업")) {
            mockMvc.perform(get("/events/" + eventId(title)))
                    .andExpect(jsonPath("$.oneDay").value(List.of("원데이 수업", "글로 적은 수업").contains(title)));
        }
    }

    private static void clazz(String title, String post, Map<Integer, String> cells) {
        int row = add("등록 예정", title, 3, post);
        Map<Integer, String> all = new HashMap<>(Map.of(EventSheet.KIND, "클래스", EventSheet.PRICE, "수강료 | 4회 | 100,000원",
                EventSheet.DEADLINE, ""));
        all.putAll(cells);
        all.forEach((column, value) -> GOOGLE.rows.get(row - 1).put(column, new FakeGoogle.Cell(value, null, false)));
    }

    @Test
    void 신청_마감이_지난_행사는_관람과_상관없이_뒤에_보이고_오늘_끝난_행사는_빠진다() throws Exception {
        int row = add("등록 예정", "관람되는 행사", 3, "a");
        GOOGLE.put(row, EventSheet.DEADLINE, TODAY.minusDays(1).toString());
        for (String viewing : List.of("관람 불가", "문의 필요", "")) {
            row = add("등록 예정", "마감 행사 " + viewing, 3, "b" + viewing.length() + viewing.hashCode());
            GOOGLE.put(row, EventSheet.VIEWING, viewing);
            GOOGLE.put(row, EventSheet.DEADLINE, TODAY.minusDays(1).toString());
        }
        row = add("등록 예정", "글로 마감한 행사", 3, "c");
        GOOGLE.put(row, EventSheet.VIEWING, "관람 불가");
        GOOGLE.put(row, EventSheet.DEADLINE, "마감");
        row = add("등록 예정", "아직 받는 행사", 3, "d");
        GOOGLE.put(row, EventSheet.VIEWING, "관람 불가");
        syncAll();
        String list = "/events?from=" + TODAY + "&to=" + TODAY.plusDays(7);
        mockMvc.perform(get(list)).andExpect(jsonPath("$.items[*].title").value(contains("아직 받는 행사", "관람되는 행사", "마감 행사 관람 불가",
                        "마감 행사 문의 필요", "마감 행사", "글로 마감한 행사")))
                .andExpect(jsonPath("$.items[5].applyClosed").value(true)).andExpect(jsonPath("$.total").value(6));
        mockMvc.perform(get("/events/search").param("q", "행사")).andExpect(jsonPath("$.items.length()").value(6));

        jdbc.update("UPDATE events SET starts_at = ?, ends_at = ? WHERE title = '아직 받는 행사'",
                java.sql.Timestamp.from(clock.instant().minusSeconds(7200)), java.sql.Timestamp.from(clock.instant().minusSeconds(60)));
        mockMvc.perform(get(list)).andExpect(jsonPath("$.items[*].title").value(org.hamcrest.Matchers.not(org.hamcrest.Matchers.hasItem("아직 받는 행사"))))
                .andExpect(jsonPath("$.total").value(5));
        // 지난날부터 보는 달력에는 남는다
        mockMvc.perform(get("/events?from=" + TODAY.minusDays(2) + "&to=" + TODAY.plusDays(7)))
                .andExpect(jsonPath("$.items.length()").value(6));
    }

    @Test
    void 구분과_장소_칸은_읽지_않는다() throws Exception {
        int row = add("등록 예정", "가상 배틀", 3, "a");
        GOOGLE.put(row, 1, "대학씬 표시");
        GOOGLE.put(row, 8, "옛 장소 문장");
        GOOGLE.put(1, 8, "이름이 바뀐 칸");
        String body = load().andReturn().getResponse().getContentAsString();
        assertThat(body).contains("가상 연습실").doesNotContain("옛 장소", "대학씬");
    }

    @Test
    @SuppressWarnings("unchecked")
    void 가격_줄이_바뀌면_바뀐_칸으로_알리고_앱에서_고쳐도_시트의_칸은_남는다() throws Exception {
        int row = add("등록 예정", "가상 배틀", 3, "a");
        String id = apply(null, event(0), null);
        GOOGLE.put(row, JUDGMENT, "등록 완료");
        GOOGLE.put(row, EventSheet.PRICE, "참가 | 1on1 | 12,000원");
        line(0).andExpect(jsonPath("$.lines[0].state").value("CHANGED"))
                .andExpect(jsonPath("$.lines[0].changes[*].field").value(contains("prices")));
        apply(id, event(0), null);
        line(0).andExpect(jsonPath("$.lines[0].state").value("SAME"));

        // 시트의 칸을 모르는 앱이 고친 것
        Map<String, Object> edited = new LinkedHashMap<>(event(0));
        Map<String, Object> source = new LinkedHashMap<>((Map<String, Object>) edited.get("source"));
        source.remove("details");
        source.put("priceNote", "앱에서 고친 가격");
        edited.put("source", source);
        authed(json(put("/events/" + id), Map.of("version", version(id), "event", edited)), admin).andExpect(status().isOk())
                .andExpect(jsonPath("$.source.details.format").value("올장르 1on1 배틀"))
                .andExpect(jsonPath("$.source.details.hosts.length()").value(2))
                .andExpect(jsonPath("$.source.details.prices.length()").value(0));
    }

    // ── 포스터 ──

    @Test
    void 포스터를_이름으로_잇고_바뀌면_교체하고_옛_파일은_지운다() throws Exception {
        byte[] first = TestImages.jpeg(40, 20);
        int row = add("등록 예정", "포스터 행사", 5, "a");
        // 맥에서 올린 이름은 풀어쓴 한글일 수 있다
        GOOGLE.put(row, POSTER, "포스터.jpg");
        GOOGLE.file("f1", java.text.Normalizer.normalize("포스터.jpg", java.text.Normalizer.Form.NFD), first, MutableClock.BASE);
        load().andExpect(jsonPath("$.events[0].poster").value("포스터.jpg"))
                .andExpect(jsonPath("$.events[0].files.length()").value(1))
                .andExpect(jsonPath("$.events[0].files[0].md5").value(FakeGoogle.md5(first)));
        Poster poster = poster("f1");
        assertThat(poster.md5()).isEqualTo(FakeGoogle.md5(first));
        String id = apply(null, event(0), poster);
        line(0).andExpect(jsonPath("$.lines[0].state").value("SAME"))
                .andExpect(jsonPath("$.lines[0].hasPoster").value(true))
                .andExpect(jsonPath("$.lines[0].posterMd5").value(poster.md5()));
        // 같은 원본이면 사진을 보내도 그대로
        assertThat(outcome(id, event(0), poster("f1"))).isEqualTo("SAME");

        byte[] second = TestImages.jpeg(60, 30);
        GOOGLE.file("f1", "포스터.jpg", second, MutableClock.BASE);
        Poster next = poster("f1");
        assertThat(outcome(id, event(0), next)).isEqualTo("UPDATED");
        mockMvc.perform(get("/events/" + id)).andExpect(jsonPath("$.posters.length()").value(1))
                .andExpect(jsonPath("$.posters[0].photoId").value(next.photoId()));
        assertThat(storage.keys().stream().filter(k -> k.contains(poster.photoId()))).isEmpty();
        line(0).andExpect(jsonPath("$.lines[0].posterMd5").value(FakeGoogle.md5(second)));
    }

    @Test
    void 앱에서_뺀_포스터는_표시가_남고_원본을_모르는_포스터는_드라이브_것으로_바꾼다() throws Exception {
        byte[] content = TestImages.jpeg(40, 20);
        GOOGLE.file("f1", "a.jpg", content, MutableClock.BASE);
        add("등록 예정", "포스터 행사", 5, "a");
        String id = apply(null, event(0), poster("f1"));

        // 원본을 모르는 행사 (이 기능 전에 넣음): 드라이브 파일이 맞다
        jdbc.update("UPDATE events SET poster_source_md5 = ''");
        assertThat(outcome(id, event(0), poster("f1"))).isEqualTo("UPDATED");
        line(0).andExpect(jsonPath("$.lines[0].posterMd5").value(FakeGoogle.md5(content)));

        Map<String, Object> without = new LinkedHashMap<>(event(0));
        int version = version(id);
        authed(json(put("/events/" + id), Map.of("version", version, "event", without)), admin).andExpect(status().isOk());
        line(0).andExpect(jsonPath("$.lines[0].hasPoster").value(false))
                .andExpect(jsonPath("$.lines[0].posterMd5").value(FakeGoogle.md5(content)));
        // 사진을 보내지 않으면 붙지 않고, 골라서 보내면 붙는다
        apply(id, event(0), null);
        line(0).andExpect(jsonPath("$.lines[0].hasPoster").value(false));
        assertThat(outcome(id, event(0), poster("f1"))).isEqualTo("UPDATED");
        line(0).andExpect(jsonPath("$.lines[0].hasPoster").value(true));
    }

    @Test
    void 시트에서_포스터_칸을_비우면_앱에서도_빠지고_다시_적으면_붙는다() throws Exception {
        byte[] content = TestImages.jpeg(40, 20);
        GOOGLE.file("f1", "a.jpg", content, MutableClock.BASE);
        add("등록 예정", "포스터 행사", 5, "a");
        String id = apply(null, event(0), poster("f1"));
        // 빼라고 하지 않으면 사진이 없어도 그대로 둔다
        apply(id, event(0), null);
        line(0).andExpect(jsonPath("$.lines[0].hasPoster").value(true));

        Map<String, Object> body = new LinkedHashMap<>(Map.of("importId", batch, "eventId", id, "version", version(id),
                "dropPoster", true, "event", event(0)));
        authed(json(post("/admin/events/import/rows"), body), admin).andExpect(jsonPath("$.outcome").value("UPDATED"));
        line(0).andExpect(jsonPath("$.lines[0].hasPoster").value(false))
                .andExpect(jsonPath("$.lines[0].posterMd5").value(org.hamcrest.Matchers.nullValue()));
        assertThat(storage.keys()).isEmpty();
        assertThat(outcome(id, event(0), poster("f1"))).isEqualTo("UPDATED");
    }

    @Test
    void 같은_이름_포스터는_최근_것부터_모두_보인다() throws Exception {
        int row = add("등록 예정", "포스터 행사", 5, "a");
        GOOGLE.put(row, POSTER, "a.jpg");
        GOOGLE.file("old", "a.jpg", TestImages.jpeg(40, 20), MutableClock.BASE);
        GOOGLE.file("new", "a.jpg", TestImages.jpeg(60, 20), MutableClock.BASE.plusSeconds(60));
        load().andExpect(jsonPath("$.events[0].files[*].fileId").value(contains("new", "old")));
    }

    @Test
    void 폴더_밖_파일과_없는_파일과_너무_큰_파일은_받지_않는다() throws Exception {
        byte[] content = TestImages.jpeg(40, 20);
        GOOGLE.files.put("out", new FakeGoogle.DriveFile("out", "a.jpg", content, MutableClock.BASE, "folder-2", null));
        GOOGLE.files.put("big", new FakeGoogle.DriveFile("big", "a.jpg", content, MutableClock.BASE, FakeGoogle.FOLDER,
                11L * 1024 * 1024));
        // 목록의 크기를 속여도 받으면서 끊는다
        GOOGLE.files.put("liar", new FakeGoogle.DriveFile("liar", "a.jpg", new byte[10 * 1024 * 1024 + 1],
                MutableClock.BASE, FakeGoogle.FOLDER, 10L));
        requestPoster("out").andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value("EVENT_POSTER_NOT_FOUND"));
        requestPoster("none").andExpect(status().isNotFound());
        requestPoster("big").andExpect(status().isContentTooLarge());
        requestPoster("liar").andExpect(status().isContentTooLarge());
        requestPoster("../x").andExpect(status().isBadRequest());
        assertThat(jdbc.queryForObject("SELECT count(*) FROM photos", Integer.class)).isZero();
    }

    // ── 적기 ──

    @Test
    void 앱에_들어간_행사를_시트에_적고_다시_누르면_적을_것이_없다() throws Exception {
        int first = add("등록 예정", "가상 배틀", 3, "a");
        int second = add("등록 예정", "가상 파티", 4, "b");
        GOOGLE.put(second, MEMO, "사람이 쓴 메모\n등록 실패: 전에 실패함");
        List<Map<String, Object>> handled = syncAll();
        assertThat(GOOGLE.value(first, JUDGMENT)).isEqualTo("등록 완료");
        // 2027-01-01 같은 날짜가 아니라 시트의 날짜 번호 (1899-12-30부터의 날수, 서울 시각)
        Instant seoul = clock.instant().plus(Duration.ofHours(9));
        double serial = Duration.between(Instant.parse("1899-12-30T00:00:00Z"), seoul).toMinutes() / 1440d;
        assertThat((Double) GOOGLE.value(first, REGISTERED)).isEqualTo(serial);
        assertThat(GOOGLE.value(first, MEMO)).isNull();
        assertThat(GOOGLE.value(second, MEMO)).isEqualTo("사람이 쓴 메모");
        assertThat(Set.copyOf(GOOGLE.writtenColumns)).containsOnly(JUDGMENT, MEMO, REGISTERED);

        GOOGLE.writtenColumns.clear();
        results(handled).andExpect(jsonPath("$.written").value(0)).andExpect(jsonPath("$.skipped.length()").value(0));
        assertThat(GOOGLE.writtenColumns).isEmpty();
        load().andExpect(jsonPath("$.events[0].written").value(true));
    }

    @Test
    void 적기에_실패해도_다시_누르면_행사는_그대로이고_시트만_채워진다() throws Exception {
        int row = add("등록 예정", "가상 배틀", 3, "a");
        String id = apply(null, event(0), null);
        List<Map<String, Object>> handled = List.of(handled("가상 배틀", 3, id, null));
        GOOGLE.fail(":batchUpdate", 500);
        authed(json(post("/admin/events/import/sheet/results"), Map.of("events", handled)), admin)
                .andExpect(status().isServiceUnavailable());
        assertThat(GOOGLE.value(row, JUDGMENT)).isEqualTo("등록 예정");
        GOOGLE.failPath = null;
        line(0).andExpect(jsonPath("$.lines[0].state").value("SAME"));
        results(handled).andExpect(jsonPath("$.written").value(1));
        assertThat(GOOGLE.value(row, JUDGMENT)).isEqualTo("등록 완료");
        assertThat(jdbc.queryForObject("SELECT count(*) FROM events", Integer.class)).isEqualTo(1);
    }

    @Test
    void 최신화_필요는_바뀐_내용을_반영한_뒤에만_등록_완료가_된다() throws Exception {
        int row = add("등록 예정", "가상 배틀", 3, "a");
        syncAll();
        String id = eventId("가상 배틀");
        Object registeredAt = GOOGLE.value(row, REGISTERED);
        GOOGLE.put(row, JUDGMENT, "최신화 필요");
        clock.advance(Duration.ofHours(1));
        admin = testTokens.again(admin, ClientType.APP);

        // 시트를 아직 안 고쳤다
        load().andExpect(jsonPath("$.events[0].stale").value(true)).andExpect(jsonPath("$.events[0].done").value(true))
                .andExpect(jsonPath("$.missing.length()").value(0));
        line(0).andExpect(jsonPath("$.lines[0].state").value("SAME"));
        results(List.of(handled("가상 배틀", 3, id, null))).andExpect(jsonPath("$.written").value(0))
                .andExpect(jsonPath("$.skipped.length()").value(0));
        assertThat(GOOGLE.value(row, JUDGMENT)).isEqualTo("최신화 필요");

        // 고쳤지만 넣지 못했다
        GOOGLE.put(row, EventSheet.PLACE_NAME, "바뀐 연습실");
        line(0).andExpect(jsonPath("$.lines[0].state").value("CHANGED"));
        results(List.of(handled("가상 배틀", 3, id, "잠시 문제"))).andExpect(jsonPath("$.written").value(1));
        assertThat(GOOGLE.value(row, JUDGMENT)).isEqualTo("최신화 필요");

        apply(id, event(0), null);
        Map<String, Object> done = new LinkedHashMap<>(handled("가상 배틀", 3, id, null));
        done.put("reflected", true);
        results(List.of(done)).andExpect(jsonPath("$.written").value(1));
        assertThat(GOOGLE.value(row, JUDGMENT)).isEqualTo("등록 완료");
        assertThat(GOOGLE.value(row, REGISTERED)).isEqualTo(registeredAt);
        assertThat(GOOGLE.value(row, MEMO)).isNull();
        mockMvc.perform(get("/events/" + id)).andExpect(jsonPath("$.placeName").value("바뀐 연습실"));
    }

    @Test
    void 고쳐야_하는_새_행사만_판단_대기로_바뀐다() throws Exception {
        int planned = add("등록 예정", "지역을 모르는 행사", 3, "a");
        int tooLong = add("등록 예정", "안내가 긴 행사", 3, "b");
        int unlucky = add("등록 예정", "잠깐 오류 난 행사", 3, "c");
        int done = add("등록 완료", "올린 행사", 3, "d");
        int stale = add("최신화 필요", "다시 볼 행사", 3, "e");
        for (int row : List.of(planned, done, stale)) {
            GOOGLE.put(row, EventSheet.AREA, "지역 문의 필요");
        }
        GOOGLE.put(tooLong, EventSheet.INFO, "가".repeat(6000));
        List<Map<String, Object>> handled = List.of(handled("지역을 모르는 행사", 3, null, "지역"), handled("안내가 긴 행사", 3, null, "안내"),
                handled("잠깐 오류 난 행사", 3, null, "잠시 뒤 다시"), handled("올린 행사", 3, null, "지역"), handled("다시 볼 행사", 3, null, "지역"));
        results(handled).andExpect(jsonPath("$.written").value(5)).andExpect(jsonPath("$.skipped.length()").value(0));
        assertThat(GOOGLE.value(planned, JUDGMENT)).isEqualTo("판단 대기");
        assertThat(GOOGLE.value(planned, MEMO)).isEqualTo("등록 실패: 지역");
        assertThat(GOOGLE.value(tooLong, JUDGMENT)).isEqualTo("판단 대기");
        assertThat(GOOGLE.value(unlucky, JUDGMENT)).isEqualTo("등록 예정");
        assertThat(GOOGLE.value(done, JUDGMENT)).isEqualTo("등록 완료");
        assertThat(GOOGLE.value(stale, JUDGMENT)).isEqualTo("최신화 필요");

        // 같은 화면에서 다시 적어도 조용하다
        results(handled).andExpect(jsonPath("$.written").value(0)).andExpect(jsonPath("$.skipped.length()").value(0));

        // 고쳐서 되돌리면 다시 읽는다
        GOOGLE.put(planned, EventSheet.AREA, "서울 가상구");
        GOOGLE.put(planned, JUDGMENT, "등록 예정");
        load().andExpect(jsonPath("$.events[?(@.row == " + planned + ")].event.title").value("지역을 모르는 행사"));
    }

    @Test
    void 못_넣은_이유는_메모_끝에_한_줄이고_사람이_쓴_글과_식은_그대로다() throws Exception {
        int broken = add("등록 예정", "틀린 행사", 3, "a");
        GOOGLE.put(broken, MEMO, "사람이 쓴 메모\n\n둘째 문단\n등록 실패: 옛 이유");
        int formula = add("등록 예정", "식이 있는 행사", 3, "b");
        GOOGLE.rows.get(formula - 1).put(MEMO, new FakeGoogle.Cell("링크", null, true));
        results(List.of(handled("틀린 행사", 3, null, "유형\n기타"), handled("식이 있는 행사", 3, null, "날짜")))
                .andExpect(jsonPath("$.written").value(1))
                .andExpect(jsonPath("$.skipped.length()").value(1))
                .andExpect(jsonPath("$.skipped[0].why").value("MEMO_KEPT"))
                .andExpect(jsonPath("$.skipped[0].reason").value("날짜"));
        assertThat(GOOGLE.value(broken, MEMO)).isEqualTo("사람이 쓴 메모\n\n둘째 문단\n등록 실패: 유형 기타");
        assertThat(GOOGLE.value(broken, JUDGMENT)).isEqualTo("등록 예정");
        assertThat(GOOGLE.value(broken, REGISTERED)).isNull();
        assertThat(GOOGLE.value(formula, MEMO)).isEqualTo("링크");
    }

    @Test
    void 그사이_시트가_바뀌면_지금_줄에_적고_사람이_바꾼_판단은_덮지_않는다() throws Exception {
        add("등록 예정", "밀린 행사", 3, "a");
        add("등록 예정", "이름이 바뀐 행사", 3, "b");
        add("등록 예정", "안 하기로 한 행사", 3, "c");
        add("등록 예정", "지운 행사", 3, "d");
        List<Map<String, Object>> handled = new ArrayList<>();
        for (int i = 0; i < 4; i++) {
            Map<String, Object> event = event(i);
            handled.add(handled((String) event.get("title"), 3, apply(null, event, null), null));
        }
        handled.add(handled("앱에 없는 행사", 3, UUID.randomUUID().toString(), null));
        GOOGLE.put(3, EventSheet.TITLE, "새 이름");
        GOOGLE.rows.get(2).put(EventSheet.TITLE, new FakeGoogle.Cell("새 이름", POST + "b/", true));
        GOOGLE.put(4, JUDGMENT, "등록 안 함");
        GOOGLE.rows.remove(4);
        GOOGLE.rows.add(1, row("등록 예정", "끼어든 행사", 3, "z"));

        results(handled).andExpect(jsonPath("$.written").value(2))
                .andExpect(jsonPath("$.skipped[?(@.title == '안 하기로 한 행사')].why").value("JUDGMENT_CHANGED"))
                .andExpect(jsonPath("$.skipped[?(@.title == '지운 행사')].why").value("NOT_FOUND"))
                .andExpect(jsonPath("$.skipped.length()").value(3))
                .andExpect(jsonPath("$.misplaced.length()").value(0));
        assertThat(GOOGLE.value(2, JUDGMENT)).isEqualTo("등록 예정");
        assertThat(GOOGLE.value(3, JUDGMENT)).isEqualTo("등록 완료");
        assertThat(GOOGLE.value(4, JUDGMENT)).isEqualTo("등록 완료");
        assertThat(GOOGLE.value(5, JUDGMENT)).isEqualTo("등록 안 함");
    }

    @Test
    void 읽고_쓰는_사이에_줄이_밀리면_어느_행인지_알린다() throws Exception {
        add("등록 예정", "가상 배틀", 3, "a");
        String id = apply(null, event(0), null);
        GOOGLE.beforeWrite = () -> GOOGLE.rows.add(1, row("등록 안 함", "끼어든 행사", 3, "z"));
        results(List.of(handled("가상 배틀", 3, id, null))).andExpect(jsonPath("$.misplaced").value(contains(2)));
    }

    @Test
    void 이름과_날짜가_같은_두_줄은_앞줄만_앱의_행사다() throws Exception {
        add("등록 예정", "가상 배틀", 3, "a");
        add("등록 예정", "가상 배틀", 3, "a");
        String id = apply(null, event(0), null);
        results(List.of(handled("가상 배틀", 3, null, "겹침"), handled("가상 배틀", 3, id, null)))
                .andExpect(jsonPath("$.written").value(2));
        assertThat(GOOGLE.value(2, JUDGMENT)).isEqualTo("등록 완료");
        assertThat(GOOGLE.value(3, JUDGMENT)).isEqualTo("등록 예정");
        assertThat(GOOGLE.value(3, MEMO)).isEqualTo("등록 실패: 겹침");
    }

    // ── 도우미 ──

    // ── 행사 탭과 가격 탭 ──

    @Test
    void 행사와_가격_두_탭을_읽어_넣고_결과를_제_칸에_적는다() throws Exception {
        GOOGLE.twoTabs();
        LocalDate day = TODAY.plusDays(5);
        int row = page("E1", "가상 워크샵", "워크샵, 배틀", day.toString(), "a");
        GOOGLE.put(row, 30, "비밀 메모");
        GOOGLE.prices.add(FakeGoogle.cells(List.of("E1", "수강료", "1차", "10,000", "", "", TODAY.minusDays(1), "", "", "", "구글폼", "https://forms.example.com/a", "", "")));
        GOOGLE.prices.add(FakeGoogle.cells(List.of("E1", "수강료", "2차", "12000", "음료 포함", TODAY, TODAY.plusDays(2), "18:00", "", "", "구글폼", "https://forms.example.com/a", "", "")));
        GOOGLE.prices.add(FakeGoogle.cells(List.of("E9", "참가", "주인 없는 줄", "1000", "", "", "", "", "", "", "", "", "", "")));

        String body = load().andExpect(jsonPath("$.events.length()").value(1))
                .andExpect(jsonPath("$.rejected.length()").value(1))
                .andExpect(jsonPath("$.rejected[0].reason").value("행사 탭에 없는 행사 ID: E9"))
                .andReturn().getResponse().getContentAsString();
        assertThat(body).doesNotContain("비밀 메모");
        String id = apply(null, event(0), null);

        mockMvc.perform(get("/events/{id}", id)).andExpect(status().isOk())
                .andExpect(jsonPath("$.source.details.page.mainKind").value("WORKSHOP"))
                .andExpect(jsonPath("$.source.details.page.dates").value(contains(day.toString())))
                .andExpect(jsonPath("$.source.details.page.rule").value("예선: 가상 규칙"))
                .andExpect(jsonPath("$.source.details.prices[1].sale.won").value(12000))
                .andExpect(jsonPath("$.source.details.prices[1].sale.closesAt").value("18:00"))
                .andExpect(jsonPath("$.source.timeKnown").value("FULL"))
                .andExpect(jsonPath("$.description").value("[소개]\n가상 소개\n[룰]\n예선: 가상 규칙"));
        mockMvc.perform(get("/events").param("from", TODAY.toString()).param("to", TODAY.plusDays(20).toString())).andExpect(status().isOk())
                .andExpect(jsonPath("$.items[0].source.details.page.mainKind").value("WORKSHOP"))
                .andExpect(jsonPath("$.items[0].source.details.prices[1].sale.won").value(12000))
                .andExpect(jsonPath("$.items[0].source.details.prices[1].sale.url").doesNotExist());

        results(List.of(handled("가상 워크샵", 5, id, null))).andExpect(jsonPath("$.written").value(1))
                .andExpect(jsonPath("$.misplaced.length()").value(0));
        assertThat(GOOGLE.value(row, 1)).isEqualTo("등록 완료");
        assertThat(GOOGLE.value(row, 31)).isInstanceOf(Double.class);
        assertThat(GOOGLE.value(row, 30)).isEqualTo("비밀 메모");

        // 가격 줄의 상태만 바뀌어도 바뀐 것으로 본다
        GOOGLE.prices.get(2).put(8, new FakeGoogle.Cell("매진", null, false));
        line(0).andExpect(jsonPath("$.lines[0].state").value("CHANGED")).andExpect(jsonPath("$.lines[0].changes[0].field").value("prices"));
        apply(id, event(0), null);
        line(0).andExpect(jsonPath("$.lines[0].state").value("SAME"));
    }

    private static int page(String id, String title, String kinds, String dates, String post) {
        List<String> values = new ArrayList<>(java.util.Collections.nCopies(EventSheet.TWO_TABS.header().size(), ""));
        Map<String, String> cells = Map.ofEntries(Map.entry("행사 ID", id), Map.entry("등록 판단", "등록 예정"), Map.entry("유형", kinds),
                Map.entry("행사명", title), Map.entry("장르", "올장르"), Map.entry("날짜", dates), Map.entry("시작", "15:00"),
                Map.entry("끝", "20:00"), Map.entry("지역", "서울 가상구"), Map.entry("장소명", "가상홀"), Map.entry("주소", "없음"),
                Map.entry("참가 자격", "없음"), Map.entry("자격 조건", "없음"), Map.entry("소개", "가상 소개"), Map.entry("룰", "예선: 가상 규칙"),
                Map.entry("주최", "가상 크루 @crew.virtual"), Map.entry("인스타 원본", POST + post + "/"),
                Map.entry("마지막 확인", TODAY.toString()));
        cells.forEach((name, value) -> values.set(EventSheet.TWO_TABS.header().indexOf(name), value));
        GOOGLE.rows.add(FakeGoogle.cells(values));
        return GOOGLE.rows.size();
    }

    private record Poster(String photoId, String md5) {
    }

    /** 지어낸 행사 한 줄을 더하고 시트의 행 번호를 돌려준다 */
    private static int add(String judgment, String title, int day, String post) {
        GOOGLE.rows.add(row(judgment, title, day, post));
        return GOOGLE.rows.size();
    }

    private static Map<Integer, FakeGoogle.Cell> row(String judgment, String title, int day, String post) {
        Map<Integer, FakeGoogle.Cell> row = new TreeMap<>();
        Map.ofEntries(Map.entry(JUDGMENT, judgment), Map.entry(1, "전체씬"), Map.entry(EventSheet.KIND, "배틀, 파티"),
                Map.entry(EventSheet.GENRE, "올장르"), Map.entry(EventSheet.WHEN, when(day)),
                Map.entry(EventSheet.RULE, "[사이드] 가상 1on1"), Map.entry(EventSheet.PRICE, "참가 | 1on1 | 10,000원\n관람 | 관람 | 5000₩"),
                Map.entry(EventSheet.DEADLINE, "입금순 마감"), Map.entry(EventSheet.CHECKED, TODAY.toString()),
                Map.entry(EventSheet.FORMAT, "올장르 1on1 배틀"), Map.entry(EventSheet.VIEWING, "관람 가능"),
                Map.entry(EventSheet.ACCOUNT, "@crew.virtual"), Map.entry(EventSheet.AREA, "서울 가상구"),
                Map.entry(EventSheet.PLACE_NAME, "가상 연습실"), Map.entry(EventSheet.ADDRESS, "서울 가상구 가상로 1"),
                Map.entry(EventSheet.LINEUP, "DJ: 가상 디제이\nJUDGE: 가상 저지"), Map.entry(EventSheet.APPLY_VIA, "구글폼"),
                Map.entry(EventSheet.EARLY_BIRD, TODAY.plusDays(1).toString()))
                .forEach((column, value) -> row.put(column, new FakeGoogle.Cell(value, null, false)));
        row.put(EventSheet.HOST, new FakeGoogle.Cell("가상 크루\n가상 동아리", "https://www.instagram.com/crew.virtual/\n", false));
        row.put(EventSheet.TITLE, new FakeGoogle.Cell(title, POST + post + "/", true));
        row.put(EventSheet.APPLY, new FakeGoogle.Cell("구글폼", "https://forms.example.com/" + post, true));
        return row;
    }

    private static String when(int day) {
        LocalDate date = TODAY.plusDays(day);
        return "%d년 %d월 %d일 (%s) 19:00".formatted(date.getYear(), date.getMonthValue(), date.getDayOfMonth(),
                "월화수목금토일".charAt(date.getDayOfWeek().getValue() - 1));
    }

    private ResultActions load() throws Exception {
        return authed(get("/admin/events/import/sheet"), admin).andExpect(status().isOk());
    }

    /** 불러온 {@code index}번째 행사 칸 */
    private Map<String, Object> event(int index) throws Exception {
        return JsonPath.read(load().andReturn().getResponse().getContentAsString(), "$.events[" + index + "].event");
    }

    private ResultActions line(int index) throws Exception {
        return authed(json(post("/admin/events/import/check"), Map.of("events", List.of(event(index)))), admin)
                .andExpect(status().isOk());
    }

    /** 시트의 모든 행사를 넣고 적는다. 적을 때 보낸 것을 돌려준다 */
    private List<Map<String, Object>> syncAll() throws Exception {
        List<Map<String, Object>> events = JsonPath.read(load().andReturn().getResponse().getContentAsString(),
                "$.events[*].event");
        List<Map<String, Object>> handled = new ArrayList<>();
        for (Map<String, Object> event : events) {
            Map<String, Object> one = new LinkedHashMap<>();
            one.put("title", event.get("title"));
            one.put("date", SceneTime.date(Instant.parse((String) event.get("startsAt"))).toString());
            one.put("eventId", apply(null, event, null));
            handled.add(one);
        }
        results(handled);
        return handled;
    }

    private String apply(@Nullable String eventId, Map<String, Object> event, @Nullable Poster poster) throws Exception {
        return JsonPath.read(send(eventId, event, poster), "$.eventId");
    }

    private String outcome(String eventId, Map<String, Object> event, Poster poster) throws Exception {
        return JsonPath.read(send(eventId, event, poster), "$.outcome");
    }

    private String send(@Nullable String eventId, Map<String, Object> event, @Nullable Poster poster) throws Exception {
        Map<String, Object> sent = new LinkedHashMap<>(event);
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("importId", batch);
        if (eventId != null) {
            body.put("eventId", eventId);
            body.put("version", version(eventId));
        }
        if (poster != null) {
            sent.put("posterIds", List.of(poster.photoId()));
            body.put("posterMd5", poster.md5());
        }
        body.put("event", sent);
        return authed(json(post("/admin/events/import/rows"), body), admin).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
    }

    private int version(String eventId) {
        return jdbc.queryForObject("SELECT version FROM events WHERE public_id = ?::uuid", Integer.class, eventId);
    }

    private String eventId(String title) {
        return jdbc.queryForObject("SELECT public_id::text FROM events WHERE title = ?", String.class, title);
    }

    private ResultActions requestPoster(String fileId) throws Exception {
        return authed(json(post("/admin/events/import/posters"), Map.of("fileId", fileId)), admin);
    }

    private Poster poster(String fileId) throws Exception {
        String body = requestPoster(fileId).andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        return new Poster(JsonPath.read(body, "$.photoId"), JsonPath.read(body, "$.md5"));
    }

    private static Map<String, Object> handled(String title, int day, @Nullable String eventId, @Nullable String reason) {
        Map<String, Object> row = new LinkedHashMap<>();
        row.put("title", title);
        row.put("date", TODAY.plusDays(day).toString());
        row.put("eventId", eventId);
        row.put("reason", reason);
        return row;
    }

    private ResultActions results(List<Map<String, Object>> events) throws Exception {
        return authed(json(post("/admin/events/import/sheet/results"), Map.of("events", events)), admin)
                .andExpect(status().isOk());
    }

    private static MockHttpServletRequestBuilder json(MockHttpServletRequestBuilder request, Object body) {
        return request.contentType(MediaType.APPLICATION_JSON).content(EventApiTest.json(body));
    }

    private ResultActions authed(MockHttpServletRequestBuilder request, TestTokens.Login login) throws Exception {
        return mockMvc.perform(request.header(HttpHeaders.AUTHORIZATION, "Bearer " + login.accessToken()));
    }

    private TestTokens.Login login() {
        return testTokens.login(UserStatus.ACTIVE, ClientType.APP);
    }
}
