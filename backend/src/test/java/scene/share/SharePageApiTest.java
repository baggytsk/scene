package scene.share;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.head;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Duration;
import java.time.LocalDate;
import java.util.Base64;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;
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
import scene.common.security.AuthCookies;
import scene.common.time.SceneTime;
import scene.photo.InMemoryPhotoStorage;
import scene.photo.PhotoPurpose;
import scene.photo.PhotoService;
import scene.photo.TestImages;
import scene.support.MutableClock;
import scene.support.TestClockConfiguration;
import scene.support.TestTokens;
import scene.support.TruncateTables;
import scene.user.UserStatus;

/** 공유 페이지 · 앱 링크 (FN-30 · FN-63). 공유 호스트는 link.scene.test, API는 localhost */
@SpringBootTest(properties = {
        "scene.share.base-url=https://link.scene.test",
        "scene.share.android-cert-sha256=AA:BB,CC:DD",
        "scene.share.app-store-url=https://apps.apple.com/app/id1",
        "scene.auth.web-url=https://thescene.test",
        "scene.photos.cdn-url=https://cdn.scene.test"})
@AutoConfigureMockMvc
@Import({TestcontainersConfiguration.class, TestTokens.class, TestClockConfiguration.class,
        InMemoryPhotoStorage.class})
@ExtendWith(MutableClock.Reset.class)
@TruncateTables
class SharePageApiTest {

    static final LocalDate TODAY = SceneTime.date(MutableClock.BASE);
    static final String ANDROID = "Mozilla/5.0 (Linux; Android 14; SM-S921N) KAKAOTALK";

    @Autowired
    MockMvc mockMvc;

    @Autowired
    JdbcTemplate jdbc;

    @Autowired
    TestTokens testTokens;

    @Autowired
    PhotoService photoService;

    @Autowired
    MutableClock clock;

    @Test
    void 공개_행사는_OG와_내용이_든_HTML이고_글은_이스케이프된다() throws Exception {
        TestTokens.Login admin = admin();
        UUID poster = photoService.upload(userId(admin), PhotoPurpose.EVENT, TestImages.jpeg(40, 20));
        Map<String, Object> body = event("BATTLE", "<script>alert(1)</script>\"배틀", at(1, 19), at(1, 22), "LOCKING");
        body.put("posterIds", List.of(poster.toString()));
        body.put("description", "소개 <b>굵게</b>");
        String id = publish(admin, body, null);

        mockMvc.perform(get("/e/" + id))
                .andExpect(status().isOk())
                .andExpect(content().contentTypeCompatibleWith(MediaType.TEXT_HTML))
                .andExpect(header().string(HttpHeaders.CACHE_CONTROL, "public, max-age=300"))
                .andExpect(header().string("Content-Security-Policy", containsString("img-src https://cdn.scene.test https://thescene.test;")))
                .andExpect(content().string(containsString("href=\"https://thescene.test/icons/favicon-96.png\"")))
                .andExpect(content().string(containsString(
                        "<meta property=\"og:title\" content=\"&lt;script&gt;alert(1)&lt;/script&gt;&quot;배틀\">")))
                .andExpect(content().string(containsString("<meta property=\"og:url\" content=\"https://link.scene.test/e/" + id + "\">")))
                .andExpect(content().string(containsString("<meta property=\"og:image\" content=\"https://cdn.scene.test/")))
                .andExpect(content().string(containsString("19:00, 연습실")))
                .andExpect(content().string(containsString("소개 &lt;b&gt;굵게&lt;/b&gt;")))
                .andExpect(content().string(containsString("락킹")))
                .andExpect(content().string(containsString("href=\"scene://e/" + id + "\"")))
                .andExpect(content().string(containsString("href=\"https://thescene.test/events/" + id + "\"")))
                .andExpect(content().string(containsString("https://apps.apple.com/app/id1")))
                // 스크립트는 링크 복사 하나. 실린 글과 CSP의 해시가 같아야 브라우저가 돌린다
                .andExpect(result -> {
                    String html = result.getResponse().getContentAsString();
                    assertThat(html.split("<script", -1)).hasSize(2);
                    String script = html.substring(html.indexOf("<script>") + 8, html.indexOf("</script>"));
                    assertThat(result.getResponse().getHeader("Content-Security-Policy")).contains("script-src 'sha256-"
                            + Base64.getEncoder().encodeToString(MessageDigest.getInstance("SHA-256")
                                    .digest(script.getBytes(StandardCharsets.UTF_8))) + "';");
                })
                .andExpect(content().string(containsString("data-url=\"https://link.scene.test/e/" + id + "\"")))
                .andExpect(content().string(not(containsString("안에서 보고 있어요"))))
                .andExpect(content().string(not(containsString("Google Play"))));
        // 미리보기 봇 · 링크 검사기의 HEAD
        mockMvc.perform(head("/e/" + id)).andExpect(status().isOk());
        // 앱은 서버가 준 링크를 그대로 쓴다
        mockMvc.perform(get("/events/" + id)).andExpect(jsonPath("$.shareUrl").value("https://link.scene.test/e/" + id));
    }

    @Test
    void 취소된_행사와_끝난_행사는_띠를_달고_큰_버튼은_다른_행사_보기() throws Exception {
        TestTokens.Login admin = admin();
        String canceled = publish(admin, event("JAM", "취소 잼", at(1, 19), at(1, 22)), null);
        authed(post("/events/" + canceled + "/cancel"), admin).andExpect(status().isNoContent());
        String ended = publish(admin, event("JAM", "끝난 잼", at(1, 19), at(1, 22)), null);

        mockMvc.perform(get("/e/" + canceled)).andExpect(status().isOk())
                .andExpect(content().string(containsString("취소된 행사예요")))
                .andExpect(content().string(containsString("content=\"[취소] 취소 잼\"")))
                .andExpect(content().string(containsString("<a class=\"btn primary\" href=\"https://thescene.test/events\">다른 행사 보기</a>")))
                .andExpect(content().string(containsString(">웹에서 계속 보기<")))
                .andExpect(content().string(not(containsString("웹에서 신청하기"))));
        clock.advance(Duration.ofDays(2));
        mockMvc.perform(get("/e/" + ended)).andExpect(status().isOk())
                .andExpect(content().string(containsString("지난 행사예요")))
                .andExpect(content().string(containsString(">다른 행사 보기<")));
    }

    @Test
    void 외부_신청은_마감_전에는_마감일을_지나면_현장_접수_여부를_보인다() throws Exception {
        TestTokens.Login admin = admin();
        Map<String, Object> body = event("BATTLE", "외부 배틀", at(2, 19), at(2, 22), "LOCKING");
        body.put("applyMethod", "EXTERNAL");
        body.put("externalUrl", "https://forms.example.com/a");
        body.put("externalClosesAt", at(1, 12));
        String closing = publish(admin, body, null);
        mockMvc.perform(get("/e/" + closing)).andExpect(content().string(containsString("신청 마감 ")))
                .andExpect(content().string(containsString(">웹에서 신청하기<")));

        body.put("externalClosesAt", at(-1, 12));
        String closed = publish(admin, body, null);
        mockMvc.perform(get("/e/" + closed)).andExpect(content().string(containsString("사전 예매 종료")))
                .andExpect(content().string(not(containsString("현장 접수만"))))
                .andExpect(content().string(containsString(">웹에서 보기<")));
        body.put("onsiteAlso", true);
        String onsite = publish(admin, body, null);
        mockMvc.perform(get("/e/" + onsite)).andExpect(content().string(containsString("현장 접수만 가능해요")));
    }

    @Test
    void 볼_수_없는_행사와_동아리는_모두_같은_404이고_OG가_없다() throws Exception {
        TestTokens.Login admin = admin();
        String pending = id(create(login(), event("JAM", "검수 대기", at(1, 19), at(1, 22)), null)
                .andExpect(status().isCreated()));
        String gone = publish(admin, event("JAM", "지움", at(1, 19), at(1, 22)), null);
        authed(delete("/events/" + gone), admin).andExpect(status().isNoContent());
        TestTokens.Login owner = login();
        String club = club(owner, null, "지울 크루");
        authed(delete("/clubs/" + club), owner).andExpect(status().isNoContent());

        for (String path : List.of("/e/" + pending, "/e/" + gone, "/e/" + UUID.randomUUID(), "/e/abc", "/c/" + club,
                "/c/" + UUID.randomUUID(), "/c/not-a-uuid")) {
            mockMvc.perform(get(path)).andExpect(status().isNotFound())
                    .andExpect(content().contentTypeCompatibleWith(MediaType.TEXT_HTML))
                    .andExpect(content().string(containsString("볼 수 없는 내용이에요")))
                    .andExpect(content().string(not(containsString("og:"))));
        }
        // 서비스 관리자 토큰을 보내도 공유 페이지는 Access를 읽지 않아 같다
        authed(get("/e/" + pending), admin).andExpect(status().isNotFound());
        // Thymeleaf를 넣어도 API의 404는 JSON 그대로
        mockMvc.perform(get("/events/" + UUID.randomUUID())).andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("EVENT_NOT_FOUND"));
    }

    @Test
    void 동아리는_공개_정보와_다가오는_공개_행사만_Android는_intent_주소() throws Exception {
        TestTokens.Login owner = admin();
        UUID cover = photoService.upload(userId(owner), PhotoPurpose.CLUB_COVER, TestImages.jpeg(40, 20));
        String club = club(owner, cover, "Dance P.O.zz");
        String upcoming = publish(owner, event("JAM", "락킹 세션 vol.4", at(3, 19), at(3, 22)), club);
        String past = publish(owner, event("JAM", "지난 잼", at(1, 19), at(1, 20)), club);
        clock.advance(Duration.ofDays(2));

        mockMvc.perform(get("/c/" + club).header(HttpHeaders.USER_AGENT, ANDROID))
                .andExpect(status().isOk())
                .andExpect(header().string(HttpHeaders.VARY, containsString("User-Agent")))
                .andExpect(content().string(containsString("<meta property=\"og:title\" content=\"Dance P.O.zz\">")))
                .andExpect(content().string(containsString("<meta property=\"og:image\" content=\"https://cdn.scene.test/")))
                .andExpect(content().string(containsString("서울, 크루")))
                .andExpect(content().string(containsString("지금 카카오톡 안에서 보고 있어요")))
                .andExpect(content().string(containsString("href=\"kakaotalk://web/openExternal?url=https%3A%2F%2Flink.scene.test%2Fc%2F" + club + "\"")))
                .andExpect(content().string(containsString("공개 정보만 보여요")))
                .andExpect(content().string(containsString("락킹 세션 vol.4")))
                .andExpect(content().string(containsString("href=\"https://link.scene.test/e/" + upcoming + "\"")))
                .andExpect(content().string(not(containsString("지난 잼"))))
                .andExpect(content().string(containsString("intent://c/" + club
                        + "#Intent;scheme=scene;package=kr.co.thescene.app;S.browser_fallback_url="
                        + "https%3A%2F%2Fthescene.test%2Fclubs%2F" + club + ";end")))
                .andExpect(content().string(containsString("href=\"https://thescene.test/clubs/" + club + "\"")));
        mockMvc.perform(get("/clubs/" + club)).andExpect(jsonPath("$.shareUrl").value("https://link.scene.test/c/" + club));
        mockMvc.perform(get("/e/" + past).header(HttpHeaders.USER_AGENT, "Mozilla/5.0 (iPhone) Instagram 300.0"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("지금 인스타그램 안에서 보고 있어요")))
                .andExpect(content().string(not(containsString("openExternal"))));
    }

    @Test
    void 동아리_버튼은_모집_상태와_가입_방식을_따른다() throws Exception {
        TestTokens.Login owner = login();
        String club = club(owner, null, "버튼 크루");
        for (var expected : Map.of("false,'APPROVAL'", ">모집하지 않아요<", "true,'APPROVAL'", ">웹에서 가입 신청하기<",
                "true,'AUTO'", ">웹에서 바로 가입하기<").entrySet()) {
            jdbc.update("UPDATE clubs SET (recruiting, join_policy) = (" + expected.getKey() + ") WHERE public_id = ?",
                    UUID.fromString(club));
            boolean closed = expected.getKey().startsWith("false");
            mockMvc.perform(get("/c/" + club)).andExpect(content().string(containsString(expected.getValue())))
                    .andExpect(content().string(closed ? containsString(">다른 동아리 보기<") : not(containsString(">다른 동아리 보기<"))));
        }
    }

    @Test
    void 만료된_토큰이_붙어_와도_공유_페이지는_뜬다() throws Exception {
        TestTokens.Login admin = admin();
        String id = publish(admin, event("JAM", "잼", at(3, 19), at(3, 22)), null);
        clock.advance(Duration.ofHours(1));
        authed(get("/events/" + id), admin).andExpect(status().isUnauthorized());
        authed(get("/e/" + id), admin).andExpect(status().isOk());
        mockMvc.perform(get("/e/" + id).cookie(new jakarta.servlet.http.Cookie(AuthCookies.ACCESS, admin.accessToken())))
                .andExpect(status().isOk());
    }

    @Test
    void 앱_링크_확인_파일() throws Exception {
        mockMvc.perform(get("/.well-known/apple-app-site-association"))
                .andExpect(status().isOk())
                .andExpect(content().contentType(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$.applinks.details[0].appIDs[0]").value("G62WS9665S.kr.co.thescene.app"))
                .andExpect(jsonPath("$.applinks.details[0].components[0]['/']").value("/e/*"))
                .andExpect(jsonPath("$.applinks.details[0].components[1]['/']").value("/c/*"));
        mockMvc.perform(get("/.well-known/assetlinks.json"))
                .andExpect(status().isOk())
                .andExpect(content().contentType(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$[0].relation[0]").value("delegate_permission/common.handle_all_urls"))
                .andExpect(jsonPath("$[0].target.package_name").value("kr.co.thescene.app"))
                .andExpect(jsonPath("$[0].target.sha256_cert_fingerprints[1]").value("CC:DD"));
        mockMvc.perform(head("/.well-known/assetlinks.json")).andExpect(status().isOk());
    }

    @Test
    void 공유_호스트는_공유_경로만_받는다() throws Exception {
        TestTokens.Login admin = admin();
        String id = publish(admin, event("JAM", "잼", at(3, 19), at(3, 22)), null);

        mockMvc.perform(onShareHost(get("/e/" + id))).andExpect(status().isOk());
        mockMvc.perform(onShareHost(head("/e/" + id))).andExpect(status().isOk());
        mockMvc.perform(onShareHost(get("/.well-known/apple-app-site-association"))).andExpect(status().isOk());
        mockMvc.perform(onShareHost(get("/clubs"))).andExpect(status().isNotFound());
        mockMvc.perform(onShareHost(get("/events/" + id))).andExpect(status().isNotFound());
        mockMvc.perform(onShareHost(post("/auth/refresh"))).andExpect(status().isNotFound());
        // API 호스트는 그대로
        mockMvc.perform(get("/clubs")).andExpect(status().isOk());
    }

    private static MockHttpServletRequestBuilder onShareHost(MockHttpServletRequestBuilder request) {
        return request.with(r -> {
            r.setServerName("link.scene.test");
            return r;
        });
    }

    // ── 도우미 ──

    private static String at(int days, int hour) {
        return SceneTime.startOf(TODAY.plusDays(days)).plusSeconds(hour * 3600L).toString();
    }

    private static Map<String, Object> event(String kind, String title, String startsAt, String endsAt,
            String... genres) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("kind", kind);
        body.put("title", title);
        body.put("startsAt", startsAt);
        body.put("endsAt", endsAt);
        body.put("region", "SEOUL");
        body.put("placeName", "연습실");
        body.put("address", "서울 마포구 어딘가 1");
        body.put("paid", false);
        body.put("applyMethod", "IN_APP");
        body.put("genres", List.of(genres));
        return body;
    }

    private String publish(TestTokens.Login admin, Map<String, Object> event, String hostClubId) throws Exception {
        return id(create(admin, event, hostClubId).andExpect(status().isCreated())
                .andExpect(jsonPath("$.status").value("PUBLISHED")));
    }

    private ResultActions create(TestTokens.Login login, Map<String, Object> event, String hostClubId)
            throws Exception {
        String body = "{" + (hostClubId == null ? "" : "\"hostClubId\":\"" + hostClubId + "\",")
                + "\"event\":" + json(event) + "}";
        return authed(post("/events").contentType(MediaType.APPLICATION_JSON).content(body), login);
    }

    private String club(TestTokens.Login owner, UUID cover, String name) throws Exception {
        Map<String, Object> body = new HashMap<>(Map.of("type", "CREW", "name", name, "region", "SEOUL"));
        if (cover != null) {
            body.put("coverPhotoId", cover.toString());
        }
        String location = authed(post("/clubs").contentType(MediaType.APPLICATION_JSON).content(json(body)), owner)
                .andExpect(status().isCreated())
                .andReturn().getResponse().getHeader(HttpHeaders.LOCATION);
        return location.substring("/clubs/".length());
    }

    private static String id(ResultActions result) throws Exception {
        return JsonPath.read(result.andReturn().getResponse().getContentAsString(), "$.eventId");
    }

    private static String json(Object value) {
        if (value == null) {
            return "null";
        }
        if (value instanceof Map<?, ?> map) {
            return map.entrySet().stream()
                    .map(e -> "\"" + e.getKey() + "\":" + json(e.getValue()))
                    .collect(Collectors.joining(",", "{", "}"));
        }
        if (value instanceof List<?> list) {
            return list.stream().map(SharePageApiTest::json).collect(Collectors.joining(",", "[", "]"));
        }
        if (value instanceof Boolean || value instanceof Number) {
            return value.toString();
        }
        return "\"" + value.toString().replace("\\", "\\\\").replace("\"", "\\\"") + "\"";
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
