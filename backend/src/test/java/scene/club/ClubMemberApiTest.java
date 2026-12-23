package scene.club;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
import java.util.HashMap;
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
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.AbstractMockHttpServletRequestBuilder;
import scene.TestcontainersConfiguration;
import scene.auth.ClientType;
import scene.photo.InMemoryPhotoStorage;
import scene.photo.PhotoPurpose;
import scene.photo.PhotoService;
import scene.photo.TestImages;
import scene.support.TestTokens;
import scene.support.TruncateTables;
import scene.user.UserStatus;

/** 부원 목록 · 내 동아리 프로필 · 동아리 삭제. 진짜 토큰 · 필터 체인 · DB, 사진 저장소만 메모리 */
@SpringBootTest
@AutoConfigureMockMvc
@Import({TestcontainersConfiguration.class, TestTokens.class, InMemoryPhotoStorage.class})
@TruncateTables
class ClubMemberApiTest {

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
    }

    // ── 부원 목록 ──

    @Test
    void 부원_목록은_소유자_먼저_역할_순이고_실명은_부원_역할_관리_권한자만_본다() throws Exception {
        TestTokens.Login owner = login("소유자실명");
        String club = club(owner, null);
        TestTokens.Login viewer = login("뷰어실명");
        TestTokens.Login member = login("멤버실명");
        TestTokens.Login staff = login("운영진실명");
        joinAs(club, viewer, "뷰어");
        joinAs(club, member, "멤버");
        joinAs(club, staff, "운영진");
        TestTokens.Login left = login("나간실명");
        joinAs(club, left, "멤버");
        authed(delete("/clubs/" + club + "/members/me"), left).andExpect(status().isNoContent());
        jdbc.update("UPDATE club_memberships SET nickname = '23기멤버' WHERE user_id = ?", userId(member));

        authed(get("/clubs/" + club + "/members"), member)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items.length()").value(4))
                .andExpect(jsonPath("$.items[0].userId").value(owner.userPublicId().toString()))
                .andExpect(jsonPath("$.items[0].owner").value(true))
                .andExpect(jsonPath("$.items[1].userId").value(staff.userPublicId().toString()))
                .andExpect(jsonPath("$.items[2].nickname").value("23기멤버"))
                .andExpect(jsonPath("$.items[2].role.name").value("멤버"))
                .andExpect(jsonPath("$.items[3].role.name").value("뷰어"))
                .andExpect(jsonPath("$.items[0].realName").doesNotExist());
        authed(get("/clubs/" + club + "/members"), staff)
                .andExpect(jsonPath("$.items[2].realName").value("멤버실명"));
        authed(get("/clubs/" + club + "/members"), owner)
                .andExpect(jsonPath("$.items[3].realName").value("뷰어실명"));
        expectProblem(authed(get("/clubs/" + club + "/members"), left), 403, "FORBIDDEN");
        expectProblem(authed(get("/clubs/" + UUID.randomUUID() + "/members"), owner), 404, "CLUB_NOT_FOUND");
        mockMvc.perform(get("/clubs/" + club + "/members")).andExpect(status().isUnauthorized());
    }

    // ── 내 동아리 프로필 ──

    @Test
    void 동아리_프로필_사진은_그_동아리에서만_보이고_안_보내면_그대로이며_빼면_전역으로_돌아간다() throws Exception {
        TestTokens.Login owner = login(null);
        String club = club(owner, null);
        String other = club(owner, null);
        TestTokens.Login member = login(null);
        joinAs(club, member, "멤버");
        joinAs(other, member, "멤버");
        String first = memberPhoto(club, member);
        String mine = "$.items[1].profilePhotoThumbUrl";

        profile(member, club, Map.of("photoId", first)).andExpect(status().isOk())
                .andExpect(jsonPath("$.profilePhotoThumbUrl").value(internalThumb(first)));
        authed(get("/clubs/" + club + "/members"), owner).andExpect(jsonPath(mine).value(internalThumb(first)));
        authed(get("/clubs/" + other + "/members"), owner).andExpect(jsonPath(mine).doesNotExist());
        authed(get("/clubs/" + club), member)
                .andExpect(jsonPath("$.myMembership.profilePhotoThumbUrl").value(internalThumb(first)));

        // 사진을 모르는 옛 앱의 저장 · 같은 사진 다시 저장은 그대로
        profile(member, club, Map.of("nickname", "23기남진")).andExpect(status().isOk())
                .andExpect(jsonPath("$.profilePhotoThumbUrl").value(internalThumb(first)));
        profile(member, club, Map.of("photoId", first)).andExpect(status().isOk());
        assertThat(photoStatus(first)).isEqualTo("IN_USE");

        String second = memberPhoto(club, member);
        expectProblem(profile(member, club, Map.of("photoId", second, "removePhoto", true)), 400,
                "VALIDATION_FAILED");
        expectProblem(profile(member, other, Map.of("photoId", second)), 400, "PHOTO_NOT_USABLE");
        expectProblem(profile(owner, club, Map.of("photoId", second)), 400, "PHOTO_NOT_USABLE");
        profile(member, club, Map.of("photoId", second)).andExpect(status().isOk());
        assertThat(photoStatus(first)).isEqualTo("DELETED");

        profile(member, club, Map.of("removePhoto", true)).andExpect(status().isOk())
                .andExpect(jsonPath("$.profilePhotoThumbUrl").doesNotExist());
        assertThat(photoStatus(second)).isEqualTo("DELETED");
        profile(member, club, Map.of("removePhoto", true)).andExpect(status().isOk());
    }

    private String memberPhoto(String club, TestTokens.Login login) throws Exception {
        String body = authed(multipart("/photos").file(new MockMultipartFile("file", "a.jpg", "image/jpeg",
                TestImages.jpeg(40, 20))).param("purpose", "MEMBER_PROFILE").param("clubId", club), login)
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        return JsonPath.read(body, "$.photoId");
    }

    private static org.hamcrest.Matcher<String> internalThumb(String photoId) {
        return org.hamcrest.Matchers.endsWith("/internal/photos/" + photoId + "/thumb.jpg");
    }

    private String photoStatus(String photoId) {
        return jdbc.queryForObject("SELECT status FROM photos WHERE public_id = ?::uuid", String.class, photoId);
    }

    @Test
    void 내_동아리_프로필을_바꾸고_비우면_전역_값이_보인다() throws Exception {
        TestTokens.Login owner = login(null);
        String club = club(owner, null);
        TestTokens.Login member = login(null);
        joinAs(club, member, "멤버");
        String global = jdbc.queryForObject("SELECT nickname FROM users WHERE id = ?", String.class,
                userId(member));

        profile(member, club, Map.of("nickname", "23기남진", "bio", "팝핀"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.nickname").value("23기남진"))
                .andExpect(jsonPath("$.bio").value("팝핀"))
                .andExpect(jsonPath("$.role.name").value("멤버"));
        authed(get("/clubs/" + club), member)
                .andExpect(jsonPath("$.myMembership.nickname").value("23기남진"))
                .andExpect(jsonPath("$.myMembership.bio").value("팝핀"));
        profile(member, club, Map.of())
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.nickname").value(global));
        authed(get("/clubs/" + club), member)
                .andExpect(jsonPath("$.myMembership.nickname").doesNotExist())
                .andExpect(jsonPath("$.myMembership.bio").doesNotExist());
        assertThat(jdbc.queryForMap("SELECT nickname, bio FROM club_memberships WHERE user_id = ?", userId(member)))
                .containsEntry("nickname", null).containsEntry("bio", null);
        expectProblem(profile(member, club, Map.of("nickname", "가")), 400, "VALIDATION_FAILED");
        expectProblem(profile(login(null), club, Map.of()), 403, "FORBIDDEN");
    }

    // ── 동아리 삭제 ──

    @Test
    void 소유자_혼자면_지워지고_대표_사진_소유자_칸이_비고_같은_이름을_다시_쓸_수_있다() throws Exception {
        TestTokens.Login owner = login(null);
        UUID cover = photoService.upload(userId(owner), PhotoPurpose.CLUB_COVER, TestImages.jpeg(40, 20));
        String name = "크루" + UUID.randomUUID().toString().substring(0, 6);
        String club = club(owner, cover, name);
        TestTokens.Login applicant = login("홍길동");
        jdbc.update("UPDATE clubs SET recruiting = true WHERE public_id = ?::uuid", club);
        authed(post("/clubs/" + club + "/applications").contentType(MediaType.APPLICATION_JSON)
                .content("{\"agreed\":true}"),
                applicant).andExpect(status().isCreated());

        authed(delete("/clubs/" + club), owner).andExpect(status().isNoContent());

        Map<String, Object> row = jdbc.queryForMap("SELECT * FROM clubs WHERE public_id = ?::uuid", club);
        assertThat(row.get("deleted_at")).isNotNull();
        assertThat(row).containsEntry("owner_user_id", null).containsEntry("owner_status", null)
                .containsEntry("cover_photo_id", null);
        assertThat(jdbc.queryForObject("SELECT status FROM photos WHERE public_id = ?", String.class, cover))
                .isEqualTo("DELETED");
        assertThat(jdbc.queryForList("SELECT action FROM membership_history WHERE user_id = ? ORDER BY id",
                String.class, userId(owner))).containsExactly("CREATED", "CLUB_DELETED");
        // 소유자 멤버십은 그대로 (복구용), 지운 동아리는 어디서도 보이지 않는다
        assertThat(jdbc.queryForObject("SELECT status FROM club_memberships WHERE user_id = ?", String.class,
                userId(owner))).isEqualTo("ACTIVE");
        expectProblem(mockMvc.perform(get("/clubs/" + club)), 404, "CLUB_NOT_FOUND");
        authed(get("/me/clubs"), owner).andExpect(jsonPath("$.items.length()").value(0));
        authed(get("/me/clubs"), applicant).andExpect(jsonPath("$.items.length()").value(0));
        expectProblem(authed(delete("/clubs/" + club), owner), 404, "CLUB_NOT_FOUND");
        club(owner, null, name);
    }

    @Test
    void 부원이_남았으면_409_소유자가_아니면_403() throws Exception {
        TestTokens.Login owner = login(null);
        String club = club(owner, null);
        TestTokens.Login staff = login(null);
        joinAs(club, staff, "운영진");

        expectProblem(authed(delete("/clubs/" + club), staff), 403, "FORBIDDEN");
        expectProblem(authed(delete("/clubs/" + club), owner), 409, "CLUB_HAS_MEMBERS");
        assertThat(jdbc.queryForObject("SELECT deleted_at IS NULL FROM clubs WHERE public_id = ?::uuid",
                Boolean.class, club)).isTrue();

        authed(delete("/clubs/" + club + "/members/me"), staff).andExpect(status().isNoContent());
        authed(delete("/clubs/" + club), owner).andExpect(status().isNoContent());
    }

    // ── 도우미 ──

    private TestTokens.Login login(String realName) {
        TestTokens.Login login = testTokens.login(UserStatus.ACTIVE, ClientType.APP);
        if (realName != null) {
            jdbc.update("UPDATE users SET real_name = ? WHERE public_id = ?", realName, login.userPublicId());
        }
        return login;
    }

    private String club(TestTokens.Login owner, UUID cover) throws Exception {
        return club(owner, cover, "크루" + UUID.randomUUID().toString().substring(0, 6));
    }

    private String club(TestTokens.Login owner, UUID cover, String name) throws Exception {
        Map<String, Object> body = new HashMap<>(Map.of("type", "CREW", "name", name, "region", "SEOUL"));
        if (cover != null) {
            body.put("coverPhotoId", cover.toString());
        }
        String location = authed(post("/clubs").contentType(MediaType.APPLICATION_JSON)
                .content(ClubApiTest.json(body)), owner)
                .andExpect(status().isCreated())
                .andReturn().getResponse().getHeader(HttpHeaders.LOCATION);
        return location.substring("/clubs/".length());
    }

    private ResultActions profile(TestTokens.Login login, String club, Map<String, Object> body) throws Exception {
        return authed(put("/clubs/" + club + "/members/me/profile").contentType(MediaType.APPLICATION_JSON)
                .content(ClubApiTest.json(body)), login);
    }

    private void joinAs(String club, TestTokens.Login login, String roleName) {
        jdbc.update("""
                INSERT INTO club_memberships (club_id, user_id, status, role_id, joined_at)
                SELECT c.id, ?, 'ACTIVE', r.id, now() FROM clubs c JOIN club_roles r ON r.club_id = c.id
                WHERE c.public_id = ?::uuid AND r.name = ?
                """, userId(login), club, roleName);
    }

    private long userId(TestTokens.Login login) {
        return jdbc.queryForObject("SELECT id FROM users WHERE public_id = ?", Long.class, login.userPublicId());
    }

    private ResultActions authed(AbstractMockHttpServletRequestBuilder<?> request, TestTokens.Login login) throws Exception {
        return mockMvc.perform(request.header(HttpHeaders.AUTHORIZATION, "Bearer " + login.accessToken()));
    }

    private static ResultActions expectProblem(ResultActions result, int status, String code) throws Exception {
        return result.andExpect(status().is(status)).andExpect(jsonPath("$.code").value(code));
    }
}
