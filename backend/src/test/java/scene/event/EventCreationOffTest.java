package scene.event;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.reset;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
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
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import scene.TestcontainersConfiguration;
import scene.auth.ClientType;
import scene.photo.InMemoryPhotoStorage;
import scene.photo.PhotoPurpose;
import scene.photo.PhotoService;
import scene.photo.TestImages;
import scene.support.MutableClock;
import scene.support.TestClockConfiguration;
import scene.support.TestTokens;
import scene.support.TruncateTables;
import scene.user.UserStatus;

/** 행사 만들기를 꺼 둔 때. 준비할 행사는 잠깐 켜고 만든 뒤({@link #off()}) 끈 채로 부른다 */
@SpringBootTest(properties = "scene.event.creation=off")
@AutoConfigureMockMvc
@Import({TestcontainersConfiguration.class, TestTokens.class, TestClockConfiguration.class,
        InMemoryPhotoStorage.class})
@ExtendWith(MutableClock.Reset.class)
@TruncateTables
class EventCreationOffTest {

    static final String OFF = "EVENT_CREATION_OFF";

    @Autowired
    MockMvc mockMvc;

    @Autowired
    JdbcTemplate jdbc;

    @Autowired
    TestTokens testTokens;

    @Autowired
    PhotoService photoService;

    @MockitoSpyBean
    EventCreation creation;

    @BeforeEach
    void on() {
        doReturn(true).when(creation).on();
    }

    private void off() {
        reset(creation);
    }

    @Test
    void 설정은_on일_때만_켜지고_이상한_값은_꺼짐이다() {
        assertThat(EventCreation.read("on")).isTrue();
        assertThat(EventCreation.read(" on ")).isTrue();
        assertThat(EventCreation.read("off")).isFalse();
        assertThat(EventCreation.read("")).isFalse();
        assertThat(EventCreation.read("켜기")).isFalse();
        assertThat(EventCreation.read("true")).isFalse();
    }

    @Test
    void 로그인_없이_꺼짐을_읽고_저장해_두지_않는다() throws Exception {
        mockMvc.perform(get("/app/features"))
                .andExpect(status().isOk())
                .andExpect(header().string(HttpHeaders.CACHE_CONTROL, "no-cache"))
                .andExpect(jsonPath("$.eventCreation").value(false))
                // 키가 없으면 구글 로그인 버튼도 숨긴다
                .andExpect(jsonPath("$.googleLogin").value(false));
    }

    @Test
    void 회원도_동아리도_서비스_관리자도_만들_수_없다() throws Exception {
        Club club = club();
        TestTokens.Login admin = admin();
        off();
        expectProblem(create(login(), event()), 409, OFF)
                .andExpect(jsonPath("$.detail").value("지금은 행사를 새로 올리거나 이 내용을 바꿀 수 없어요."));
        expectProblem(create(club.owner, event(), club.id), 409, OFF);
        expectProblem(create(admin, event()), 409, OFF);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM events", Long.class)).isZero();
    }

    @Test
    void 검수_대기_행사는_고치지도_승인하지도_못하고_반려와_지우기는_된다() throws Exception {
        TestTokens.Login host = login();
        TestTokens.Login admin = admin();
        String eventId = id(create(host, event()));
        off();
        expectProblem(edit(host, eventId, version(host, eventId), with(Map.of("title", "바뀜"))), 409, OFF);
        expectProblem(saveForm(host, eventId, null, "[]"), 409, OFF);
        Review review = pending(admin);
        expectProblem(approve(admin, review), 409, OFF);
        reject(admin, review, "지금은 받지 않아요").andExpect(status().isNoContent());
        // 반려된 행사를 그대로 다시 내는 것도 새로 올리는 것이다
        expectProblem(edit(host, eventId, version(host, eventId), event()), 409, OFF);
        expectProblem(saveForm(host, eventId, null, "[]"), 409, OFF);
        authed(delete("/events/" + eventId), host).andExpect(status().isNoContent());
    }

    @Test
    void 공개된_행사는_일시와_장소만_바꿀_수_있고_서비스_관리자도_같다() throws Exception {
        TestTokens.Login host = login();
        TestTokens.Login admin = admin();
        UUID poster = upload(host);
        Map<String, Object> before = with(Map.of("description", "소개", "genres", List.of("HIPHOP"),
                "posterIds", List.of(poster)));
        String eventId = id(create(host, before));
        approve(admin, pending(admin)).andExpect(status().isNoContent());
        String adminEvent = id(create(admin, event()));
        off();

        List<Map<String, Object>> changes = List.of(Map.of("title", "다른 행사"), Map.of("kind", "JAM"),
                Map.of("genres", List.of("POPPING")), Map.of("description", "다른 소개"),
                Map.of("posterIds", List.of()), Map.of("paid", true), Map.of("lineup", "다른 사람"),
                Map.of("notes", "다른 안내"));
        for (Map<String, Object> change : changes) {
            Map<String, Object> body = new LinkedHashMap<>(before);
            body.putAll(change);
            expectProblem(edit(host, eventId, version(host, eventId), body), 409, OFF);
        }
        expectProblem(edit(admin, adminEvent, version(admin, adminEvent), with(Map.of("title", "바뀜"))), 409, OFF);

        Map<String, Object> moved = new LinkedHashMap<>(before);
        moved.put("startsAt", EventApiTest.at(2, 19));
        moved.put("endsAt", EventApiTest.at(2, 22));
        moved.put("placeName", "다른 곳");
        edit(host, eventId, version(host, eventId), moved).andExpect(status().isOk());
        approve(admin, pending(admin)).andExpect(status().isNoContent());
        authed(get("/events/" + eventId), host).andExpect(jsonPath("$.placeName").value("다른 곳"))
                .andExpect(jsonPath("$.title").value("행사"));
        authed(post("/events/" + eventId + "/cancel"), host).andExpect(status().isNoContent());
    }

    @Test
    void 공개된_행사의_양식은_정원과_마감만_바꿀_수_있다() throws Exception {
        TestTokens.Login host = login();
        TestTokens.Login admin = admin();
        String eventId = id(create(host, event()));
        String saved = saveForm(host, eventId, null, "[{\"name\":\"일반\",\"price\":0,\"capacity\":10}]")
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        String ticket = JsonPath.read(saved, "$.tickets[0].ticketId");
        approve(admin, pending(admin)).andExpect(status().isNoContent());
        off();

        String same = "{\"ticketId\":\"" + ticket + "\",\"name\":\"일반\",\"price\":0,\"capacity\":20}";
        saveForm(host, eventId, EventApiTest.at(1, 12), "[" + same + "]").andExpect(status().isOk())
                .andExpect(jsonPath("$.tickets[0].capacity").value(20));
        expectProblem(saveForm(host, eventId, null, "[" + same.replace("일반", "참가") + "]"), 409, OFF);
        expectProblem(saveForm(host, eventId, null, "[" + same + ",{\"name\":\"관람\",\"price\":0}]"), 409, OFF);
        expectProblem(saveForm(host, eventId, null, "[]"), 409, OFF);
        expectProblem(putForm(host, eventId, "\"collectContact\":true,\"collectAffiliation\":false,\"tickets\":[" + same
                + "],\"questions\":[]"), 409, OFF);
        expectProblem(putForm(host, eventId, "\"collectContact\":false,\"collectAffiliation\":false,\"tickets\":[" + same
                + "],\"questions\":[{\"label\":\"질문\",\"kind\":\"SHORT\",\"options\":[],\"required\":true}]"), 409, OFF);
    }

    /** 모은 행사는 서비스가 정리해 올린 것이라 꺼 두어도 그대로 올리고 고친다 */
    @Test
    void 모은_행사는_꺼_두어도_올리고_내용과_양식을_고친다() throws Exception {
        TestTokens.Login admin = admin();
        off();
        Map<String, Object> row = with(Map.of("applyMethod", "EXTERNAL", "externalUrl", "https://forms.example.com/a",
                "source", Map.of("hostName", "가상 크루", "checkedOn", EventApiTest.TODAY.toString(),
                        "timeKnown", "FULL")));
        String eventId = id(authed(post("/admin/events/import/rows").contentType(MediaType.APPLICATION_JSON)
                .content(EventApiTest.json(Map.of("importId", UUID.randomUUID().toString(), "event", row))), admin)
                .andExpect(status().isOk()));
        row.putAll(Map.of("title", "바뀐 이름", "description", "바뀐 소개"));
        edit(admin, eventId, version(admin, eventId), row).andExpect(status().isOk())
                .andExpect(jsonPath("$.title").value("바뀐 이름"));

        String ticket = JsonPath.read(saveForm(admin, eventId, null, "[{\"name\":\"참가\",\"price\":0}]")
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString(), "$.tickets[0].ticketId");
        putForm(admin, eventId, "\"collectContact\":true,\"collectAffiliation\":false,\"tickets\":[{\"ticketId\":\""
                + ticket + "\",\"name\":\"관람\",\"price\":0}],\"questions\":[{\"label\":\"질문\",\"kind\":\"SHORT\","
                + "\"options\":[],\"required\":true}]").andExpect(status().isOk())
                .andExpect(jsonPath("$.tickets[0].name").value("관람"));
    }

    @Test
    void 연_행사가_있는지는_지난_행사와_동아리_명의까지_본다() throws Exception {
        Club club = club();
        TestTokens.Login member = club.join("멤버");
        TestTokens.Login host = login();
        expectPresence(club.owner, false);
        String mine = id(create(host, event()));
        String ours = id(create(club.owner, event(), club.id));
        jdbc.update("""
                UPDATE events SET starts_at = starts_at - interval '30 days', ends_at = ends_at - interval '30 days'
                """);
        off();
        expectPresence(host, true);
        expectPresence(club.owner, false, club.id);
        expectPresence(member, false);
        authed(delete("/events/" + mine), host).andExpect(status().isNoContent());
        authed(delete("/events/" + ours), club.owner).andExpect(status().isNoContent());
        expectPresence(host, false);
        expectPresence(club.owner, false);
    }

    private void expectPresence(TestTokens.Login login, boolean personal, String... clubIds) throws Exception {
        String body = authed(get("/me/events/managed"), login).andExpect(status().isOk())
                .andExpect(jsonPath("$.personal").value(personal)).andReturn().getResponse().getContentAsString();
        assertThat(JsonPath.<List<String>>read(body, "$.clubIds")).containsExactly(clubIds);
    }

    private ResultActions saveForm(TestTokens.Login login, String eventId, String closesAt, String tickets)
            throws Exception {
        return putForm(login, eventId, (closesAt == null ? "" : "\"closesAt\":\"" + closesAt + "\",")
                + "\"collectContact\":false,\"collectAffiliation\":false,\"questions\":[],\"tickets\":" + tickets);
    }

    private ResultActions putForm(TestTokens.Login login, String eventId, String fields) throws Exception {
        return authed(put("/events/" + eventId + "/application-form").contentType(MediaType.APPLICATION_JSON)
                .content("{\"version\":" + version(login, eventId) + "," + fields + "}"), login);
    }

    // ── 도우미 ──

    /** 기본 행사: 내일 서울 19~22시, 앱 안 신청 */
    private static Map<String, Object> event() {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("kind", "BATTLE");
        body.put("title", "행사");
        body.put("startsAt", EventApiTest.at(1, 19));
        body.put("endsAt", EventApiTest.at(1, 22));
        body.put("region", "SEOUL");
        body.put("placeName", "연습실");
        body.put("address", "서울 마포구 어딘가 1");
        body.put("paid", false);
        body.put("applyMethod", "IN_APP");
        return body;
    }

    private static Map<String, Object> with(Map<String, Object> overrides) {
        Map<String, Object> body = event();
        body.putAll(overrides);
        return body;
    }

    private ResultActions create(TestTokens.Login login, Map<String, Object> event) throws Exception {
        return create(login, event, null);
    }

    private ResultActions create(TestTokens.Login login, Map<String, Object> event, String hostClubId)
            throws Exception {
        String body = "{" + (hostClubId == null ? "" : "\"hostClubId\":\"" + hostClubId + "\",")
                + "\"event\":" + EventApiTest.json(event) + "}";
        return authed(post("/events").contentType(MediaType.APPLICATION_JSON).content(body), login);
    }

    private ResultActions edit(TestTokens.Login login, String eventId, int version, Map<String, Object> event)
            throws Exception {
        return authed(put("/events/" + eventId).contentType(MediaType.APPLICATION_JSON)
                .content("{\"version\":" + version + ",\"event\":" + EventApiTest.json(event) + "}"), login);
    }

    private int version(TestTokens.Login login, String eventId) throws Exception {
        return JsonPath.read(authed(get("/events/" + eventId), login).andReturn().getResponse().getContentAsString(),
                "$.manage.version");
    }

    record Review(String id, int version, String eventId) {
    }

    private Review pending(TestTokens.Login admin) throws Exception {
        String page = authed(get("/admin/reviews?status=PENDING"), admin).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        return new Review(JsonPath.read(page, "$.items[0].reviewId"), JsonPath.read(page, "$.items[0].version"),
                JsonPath.read(page, "$.items[0].event.eventId"));
    }

    private ResultActions approve(TestTokens.Login admin, Review review) throws Exception {
        return authed(post("/admin/reviews/" + review.id + "/approve").contentType(MediaType.APPLICATION_JSON)
                .content("{\"version\":" + review.version + "}"), admin);
    }

    private ResultActions reject(TestTokens.Login admin, Review review, String reason) throws Exception {
        return authed(post("/admin/reviews/" + review.id + "/reject").contentType(MediaType.APPLICATION_JSON)
                .content("{\"version\":" + review.version + ",\"reason\":\"" + reason + "\"}"), admin);
    }

    private UUID upload(TestTokens.Login login) {
        return photoService.upload(userId(login), PhotoPurpose.EVENT, TestImages.jpeg(40, 20));
    }

    private Club club() throws Exception {
        TestTokens.Login owner = login();
        String name = "크루" + UUID.randomUUID().toString().substring(0, 6);
        String location = authed(post("/clubs").contentType(MediaType.APPLICATION_JSON)
                .content("{\"type\":\"CREW\",\"name\":\"" + name + "\",\"region\":\"SEOUL\"}"), owner)
                .andExpect(status().isCreated())
                .andReturn().getResponse().getHeader(HttpHeaders.LOCATION);
        return new Club(location.substring("/clubs/".length()), name, owner);
    }

    final class Club {
        final String id;
        final String name;
        final TestTokens.Login owner;

        Club(String id, String name, TestTokens.Login owner) {
            this.id = id;
            this.name = name;
            this.owner = owner;
        }

        TestTokens.Login join(String roleName) {
            TestTokens.Login login = login();
            jdbc.update("""
                    INSERT INTO club_memberships (club_id, user_id, status, role_id, joined_at)
                    SELECT c.id, ?, 'ACTIVE', r.id, now() FROM clubs c JOIN club_roles r ON r.club_id = c.id
                    WHERE c.public_id = ?::uuid AND r.name = ?
                    """, userId(login), id, roleName);
            return login;
        }
    }

    /** 서비스 관리자 (운영 절차와 같은 한 줄) */
    private TestTokens.Login admin() {
        TestTokens.Login login = login();
        jdbc.update("INSERT INTO service_admins (user_id) SELECT id FROM users WHERE public_id = ?",
                login.userPublicId());
        return login;
    }

    private static String id(ResultActions result) throws Exception {
        return JsonPath.read(result.andReturn().getResponse().getContentAsString(), "$.eventId");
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
