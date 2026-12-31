package scene.club;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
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
import scene.TestcontainersConfiguration;
import scene.auth.ClientType;
import scene.photo.InMemoryPhotoStorage;
import scene.photo.PhotoKeys;
import scene.photo.PhotoPurpose;
import scene.photo.PhotoService;
import scene.photo.TestImages;
import scene.support.TestClockConfiguration;
import scene.support.TestTokens;
import scene.support.TruncateTables;
import scene.user.UserStatus;

/** 동아리 만들기 (FN-2). 진짜 토큰 · 필터 체인 · DB, 사진 저장소만 메모리 */
@SpringBootTest
@AutoConfigureMockMvc
@Import({TestcontainersConfiguration.class, TestClockConfiguration.class, TestTokens.class,
        InMemoryPhotoStorage.class})
@TruncateTables
class ClubApiTest {

    @Autowired
    MockMvc mockMvc;

    @Autowired
    JdbcTemplate jdbc;

    @Autowired
    TestTokens testTokens;

    @Autowired
    PhotoService photoService;

    @Autowired
    InMemoryPhotoStorage storage;

    @AfterEach
    void cleanUp() {
        storage.reset();
        ClubTestSchools.delete(jdbc);
    }

    // ── 만들기 ──

    @Test
    void 대학_동아리를_만들면_소유자_멤버십과_기본_역할이_생긴다() throws Exception {
        TestTokens.Login login = login();
        UUID school = ClubTestSchools.create(jdbc, "T-서울대학교");

        String clubId = create(login, Map.of("type", "CLUB", "name", "Hype", "schoolId", school.toString(),
                "region", "SEOUL", "genres", List.of("POPPING", "BREAKING"), "intro", "첫 줄\n둘째 줄",
                "recruiting", true))
                .andExpect(status().isCreated())
                .andExpect(header().string(HttpHeaders.LOCATION, org.hamcrest.Matchers.startsWith("/clubs/")))
                .andExpect(jsonPath("$.type").value("CLUB"))
                .andExpect(jsonPath("$.name").value("Hype"))
                .andExpect(jsonPath("$.school.schoolId").value(school.toString()))
                .andExpect(jsonPath("$.school.name").value("T-서울대학교"))
                .andExpect(jsonPath("$.region").value("SEOUL"))
                .andExpect(jsonPath("$.genres").isEmpty())
                .andExpect(jsonPath("$.allGenres").value(true))
                .andExpect(jsonPath("$.intro").value("첫 줄\n둘째 줄"))
                .andExpect(jsonPath("$.recruiting").value(true))
                .andExpect(jsonPath("$.joinPolicy").value("APPROVAL"))
                .andExpect(jsonPath("$.coverPhoto").isEmpty())
                .andExpect(jsonPath("$.createdAt").isString())
                .andReturn().getResponse().getHeader(HttpHeaders.LOCATION).substring("/clubs/".length());

        long club = clubIdOf(clubId);
        long owner = userId(login);
        assertThat(jdbc.queryForList("""
                        SELECT r.name || ':' || count(p.permission) FROM club_roles r
                        LEFT JOIN club_role_permissions p ON p.role_id = r.id
                        WHERE r.club_id = ? GROUP BY r.id, r.name ORDER BY r.id
                        """, String.class, club))
                .containsExactly("운영진:9", "멤버:2", "뷰어:0");
        assertThat(jdbc.queryForMap("""
                        SELECT m.status, r.name AS role FROM club_memberships m JOIN club_roles r ON r.id = m.role_id
                        WHERE m.club_id = ? AND m.user_id = ?
                        """, club, owner))
                .containsEntry("status", "ACTIVE").containsEntry("role", "운영진");
        assertThat(jdbc.queryForObject("""
                        SELECT r.name FROM clubs c JOIN club_roles r ON r.id = c.default_join_role_id WHERE c.id = ?
                        """, String.class, club)).isEqualTo("멤버");
        assertThat(jdbc.queryForObject("SELECT owner_user_id FROM clubs WHERE id = ?", Long.class, club))
                .isEqualTo(owner);
        assertThat(jdbc.queryForMap("""
                        SELECT action, actor_user_id, to_role_name FROM membership_history
                        WHERE club_id = ? AND user_id = ?
                        """, club, owner))
                .containsEntry("action", "CREATED").containsEntry("actor_user_id", owner)
                .containsEntry("to_role_name", "운영진");
        assertThat(jdbc.queryForList("SELECT genre FROM club_genres WHERE club_id = ?", String.class, club)).isEmpty();
    }

    @Test
    void 동아리는_올장르를_보내도_받고_크루는_장르_하나까지다() throws Exception {
        TestTokens.Login login = login();
        UUID school = ClubTestSchools.create(jdbc, "T-서울대학교");
        create(login, Map.of("type", "CLUB", "name", "올장르", "schoolId", school.toString(), "region", "SEOUL",
                "genres", List.of("ALL")))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.genres").isEmpty())
                .andExpect(jsonPath("$.allGenres").value(true));
        create(login, Map.of("type", "CREW", "name", "하나", "region", "SEOUL", "genres", List.of("HOUSE")))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.genres[0]").value("HOUSE"))
                .andExpect(jsonPath("$.allGenres").value(false));

        expectProblem(create(login, Map.of("type", "CREW", "name", "둘", "region", "SEOUL",
                "genres", List.of("HOUSE", "POPPING"))), 400, "VALIDATION_FAILED");
        expectProblem(create(login, Map.of("type", "CREW", "name", "올", "region", "SEOUL",
                "genres", List.of("ALL"))), 400, "VALIDATION_FAILED");
    }

    @Test
    void 크루는_학교_없이_만들고_선택_값이_없으면_기본_값이다() throws Exception {
        create(login(), Map.of("type", "CREW", "name", "크루A", "region", "BUSAN"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.school").isEmpty())
                .andExpect(jsonPath("$.genres").isEmpty())
                .andExpect(jsonPath("$.intro").isEmpty())
                .andExpect(jsonPath("$.recruiting").value(false));
    }

    @Test
    void 대표_사진을_붙인다() throws Exception {
        TestTokens.Login login = login();
        UUID photo = upload(login);

        create(login, Map.of("type", "CREW", "name", "크루A", "region", "SEOUL", "coverPhotoId", photo.toString()))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.coverPhoto.photoId").value(photo.toString()))
                .andExpect(jsonPath("$.coverPhoto.url").isString());

        assertThat(jdbc.queryForObject("SELECT status FROM photos WHERE public_id = ?", String.class, photo))
                .isEqualTo("IN_USE");
        assertThat(jdbc.queryForObject("""
                SELECT p.public_id FROM clubs c JOIN photos p ON p.id = c.cover_photo_id
                """, UUID.class)).isEqualTo(photo);
        assertThat(storage.keys()).contains(PhotoKeys.published(photo, PhotoKeys.Variant.DISPLAY));
    }

    @Test
    void 남의_사진이면_400이고_동아리도_생기지_않는다() throws Exception {
        UUID othersPhoto = upload(login());

        expectProblem(create(login(), Map.of("type", "CREW", "name", "크루A", "region", "SEOUL",
                "coverPhotoId", othersPhoto.toString())), 400, "PHOTO_NOT_USABLE");
        assertThat(jdbc.queryForObject("SELECT count(*) FROM clubs", Long.class)).isZero();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM club_roles", Long.class)).isZero();
    }

    @Test
    void NFD_이름은_NFC로_저장되고_같은_장르는_하나로_친다() throws Exception {
        String nfd = java.text.Normalizer.normalize("남진크루", java.text.Normalizer.Form.NFD);
        create(login(), Map.of("type", "CREW", "name", "  " + nfd + " ", "region", "SEOUL",
                "genres", List.of("HOUSE", "HOUSE")))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.name").value("남진크루"))
                .andExpect(jsonPath("$.genres.length()").value(1));
    }

    // ── 검증 ──

    @Test
    void 이름_길이_학교_구분_규칙을_어기면_400() throws Exception {
        TestTokens.Login login = login();
        UUID school = ClubTestSchools.create(jdbc, "T-학교");

        expectField(create(login, Map.of("type", "CREW", "name", "A", "region", "SEOUL")), "name");
        expectField(create(login, Map.of("type", "CREW", "name", "가".repeat(31), "region", "SEOUL")), "name");
        // 이모지 하나는 UTF-16 두 칸이지만 한 글자다 (DB char_length와 같게)
        expectField(create(login, Map.of("type", "CREW", "name", "😀", "region", "SEOUL")), "name");
        expectField(create(login, Map.of("type", "CLUB", "name", "Hype", "region", "SEOUL")), "schoolId");
        expectField(create(login, Map.of("type", "CREW", "name", "Hype", "region", "SEOUL",
                "schoolId", school.toString())), "schoolId");
        expectField(create(login, Map.of("type", "CREW", "name", "Hype", "region", "SEOUL",
                "intro", "가".repeat(501))), "intro");
        expectProblem(create(login, Map.of("type", "CLUB", "name", "Hype", "region", "SEOUL",
                "schoolId", UUID.randomUUID().toString())), 400, "VALIDATION_FAILED");
        expectProblem(create(login, Map.of("type", "CREW", "name", "Hype", "region", "MARS")),
                400, "MALFORMED_REQUEST");
        assertThat(jdbc.queryForObject("SELECT count(*) FROM clubs", Long.class)).isZero();
    }

    // ── 이름 중복 ──

    @Test
    void 같은_학교에_대소문자만_다른_이름은_409_다른_학교_크루_지운_동아리는_된다() throws Exception {
        UUID a = ClubTestSchools.create(jdbc, "T-학교A");
        UUID b = ClubTestSchools.create(jdbc, "T-학교B");
        create(login(), clubIn(a, "Hype")).andExpect(status().isCreated());

        expectProblem(create(login(), clubIn(a, "hype")), 409, "CLUB_NAME_TAKEN");
        create(login(), clubIn(b, "Hype")).andExpect(status().isCreated());
        create(login(), Map.of("type", "CREW", "name", "Hype", "region", "SEOUL")).andExpect(status().isCreated());
        create(login(), Map.of("type", "CREW", "name", "Hype", "region", "SEOUL")).andExpect(status().isCreated());

        jdbc.update("""
                UPDATE clubs SET deleted_at = now(), owner_user_id = NULL, owner_status = NULL
                WHERE school_id = (SELECT id FROM schools WHERE public_id = ?)
                """, a);
        create(login(), clubIn(a, "HYPE")).andExpect(status().isCreated());
    }

    // ── 경로 규칙 ──

    @Test
    void 비로그인은_401_정지_탈퇴_대기는_403() throws Exception {
        Map<String, Object> body = Map.of("type", "CREW", "name", "크루A", "region", "SEOUL");
        expectProblem(mockMvc.perform(post("/clubs").contentType(MediaType.APPLICATION_JSON).content(json(body))),
                401, "UNAUTHORIZED");
        expectProblem(create(testTokens.login(UserStatus.SUSPENDED, ClientType.APP), body), 403,
                "ACCOUNT_SUSPENDED");
        expectProblem(create(testTokens.login(UserStatus.WITHDRAWAL_PENDING, ClientType.APP), body), 403,
                "WITHDRAWAL_PENDING");
    }

    // ── 도우미 ──

    private TestTokens.Login login() {
        return testTokens.login(UserStatus.ACTIVE, ClientType.APP);
    }

    private ResultActions create(TestTokens.Login login, Map<String, Object> body) throws Exception {
        return mockMvc.perform(post("/clubs").header(HttpHeaders.AUTHORIZATION, "Bearer " + login.accessToken())
                .contentType(MediaType.APPLICATION_JSON).content(json(body)));
    }

    static Map<String, Object> clubIn(UUID school, String name) {
        return Map.of("type", "CLUB", "name", name, "schoolId", school.toString(), "region", "SEOUL");
    }

    static String json(Map<String, Object> body) {
        return new tools.jackson.databind.json.JsonMapper().writeValueAsString(body);
    }

    private long userId(TestTokens.Login login) {
        return jdbc.queryForObject("SELECT id FROM users WHERE public_id = ?", Long.class, login.userPublicId());
    }

    private long clubIdOf(String publicId) {
        return jdbc.queryForObject("SELECT id FROM clubs WHERE public_id = ?::uuid", Long.class, publicId);
    }

    private UUID upload(TestTokens.Login login) {
        return photoService.upload(userId(login), PhotoPurpose.CLUB_COVER, TestImages.jpeg(40, 20));
    }

    private static void expectField(ResultActions result, String field) throws Exception {
        expectProblem(result, 400, "VALIDATION_FAILED").andExpect(jsonPath("$.errors[0].field").value(field));
    }

    private static ResultActions expectProblem(ResultActions result, int status, String code) throws Exception {
        return result.andExpect(status().is(status)).andExpect(jsonPath("$.code").value(code));
    }
}
