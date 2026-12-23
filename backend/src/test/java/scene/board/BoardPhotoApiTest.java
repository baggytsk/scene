package scene.board;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.stream.Collectors;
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
import scene.photo.TestImages;
import scene.support.TestTokens;
import scene.support.TruncateTables;
import scene.user.UserStatus;

/** 글 사진: 붙이기 · 순서 · 빼기 · 지우기 · 동아리 간 격리. 사진 저장소만 메모리 */
@SpringBootTest
@AutoConfigureMockMvc
@Import({TestcontainersConfiguration.class, TestTokens.class, InMemoryPhotoStorage.class})
@TruncateTables
class BoardPhotoApiTest {

    @Autowired
    MockMvc mockMvc;

    @Autowired
    JdbcTemplate jdbc;

    @Autowired
    TestTokens testTokens;

    @Autowired
    InMemoryPhotoStorage storage;

    @AfterEach
    void cleanUp() {
        storage.reset();
    }

    @Test
    void 사진은_보낸_순서로_실리고_고치면_빠진_사진만_지워진다() throws Exception {
        TestTokens.Login me = login();
        String club = club(me);
        String a = photo(club, me);
        String b = photo(club, me);
        String c = photo(club, me);

        String post = JsonPath.read(write(club, me, List.of(b, a)).andExpect(status().isCreated())
                .andExpect(jsonPath("$.photos.length()").value(2))
                .andExpect(jsonPath("$.photos[0].photoId").value(b))
                .andExpect(jsonPath("$.photos[0].url")
                        .value(org.hamcrest.Matchers.endsWith("/internal/photos/" + b + "/display.jpg")))
                .andExpect(jsonPath("$.photos[0].thumbnailUrl")
                        .value(org.hamcrest.Matchers.endsWith("/internal/photos/" + b + "/thumb.jpg")))
                .andReturn().getResponse().getContentAsString(), "$.postId");

        // 안 보내면 그대로
        edit(club, me, post, null).andExpect(status().isOk()).andExpect(jsonPath("$.photos.length()").value(2));
        // 순서 바꾸기 + 하나 빼고 하나 더하기
        edit(club, me, post, List.of(a, c)).andExpect(status().isOk())
                .andExpect(jsonPath("$.photos[0].photoId").value(a))
                .andExpect(jsonPath("$.photos[1].photoId").value(c));
        assertThat(List.of(state(a), state(b), state(c))).containsExactly("IN_USE", "DELETED", "IN_USE");
        // 뺀 사진은 다시 못 붙인다. 실패하면 글도 그대로
        expect(edit(club, me, post, List.of(b)), 400, "PHOTO_NOT_USABLE");
        send(get(path(club, post)), me).andExpect(jsonPath("$.photos.length()").value(2));
        edit(club, me, post, List.of()).andExpect(jsonPath("$.photos.length()").value(0));
        assertThat(List.of(state(a), state(c))).containsExactly("DELETED", "DELETED");
    }

    @Test
    void 글을_지우면_사진도_지운_표시가_된다() throws Exception {
        TestTokens.Login me = login();
        String club = club(me);
        String a = photo(club, me);
        String post = JsonPath.read(write(club, me, List.of(a)).andReturn().getResponse().getContentAsString(),
                "$.postId");

        send(delete(path(club, post)), me).andExpect(status().isNoContent());

        assertThat(state(a)).isEqualTo("DELETED");
    }

    @Test
    void 남의_사진_다른_동아리_사진_다른_글의_사진은_붙지_않고_글도_안_생긴다() throws Exception {
        TestTokens.Login me = login();
        TestTokens.Login member = login();
        String club = club(me);
        String other = club(me);
        join(club, member);
        String members = photo(club, member);
        String elsewhere = photo(other, me);
        String used = photo(club, me);
        write(club, me, List.of(used)).andExpect(status().isCreated());

        for (String bad : List.of(members, elsewhere, used, UUID.randomUUID().toString())) {
            expect(write(club, me, List.of(bad)), 400, "PHOTO_NOT_USABLE");
        }
        assertThat(jdbc.queryForObject("SELECT count(*) FROM posts", Long.class)).isEqualTo(1);
        assertThat(state(members)).isEqualTo("TEMP");
        // 부원이 아니면 글도 사진 주소도 못 받는다
        String post = jdbc.queryForObject("SELECT public_id::text FROM posts", String.class);
        expect(send(get(path(club, post)), login()), 403, "FORBIDDEN");
    }

    @Test
    void 열_장까지이고_같은_사진을_두_번_보내면_400() throws Exception {
        TestTokens.Login me = login();
        String club = club(me);
        List<String> ids = new ArrayList<>();
        for (int i = 0; i < 10; i++) {
            ids.add(photo(club, me));
        }
        expect(write(club, me, List.of(ids.get(0), ids.get(0))), 400, "VALIDATION_FAILED");
        write(club, me, ids).andExpect(status().isCreated()).andExpect(jsonPath("$.photos.length()").value(10));
        ids.add(photo(club, me));
        expect(write(club, me, ids), 400, "VALIDATION_FAILED");
    }

    private ResultActions write(String club, TestTokens.Login login, List<String> photos) throws Exception {
        return send(post("/clubs/" + club + "/posts").contentType(MediaType.APPLICATION_JSON)
                .content("{\"kind\":\"POST\",\"title\":\"제목\",\"body\":\"본문\"" + ids(photos) + "}"), login);
    }

    private ResultActions edit(String club, TestTokens.Login login, String post, List<String> photos)
            throws Exception {
        return send(put(path(club, post)).contentType(MediaType.APPLICATION_JSON)
                .content("{\"title\":\"제목\",\"body\":\"본문\"" + ids(photos) + "}"), login);
    }

    private static String ids(List<String> photos) {
        return photos == null ? "" : ",\"photoIds\":" + photos.stream().map(id -> "\"" + id + "\"")
                .collect(Collectors.joining(",", "[", "]"));
    }

    private String photo(String club, TestTokens.Login login) throws Exception {
        String body = send(multipart("/photos").file(new MockMultipartFile("file", "a.jpg", "image/jpeg",
                TestImages.jpeg(40, 20))).param("purpose", "CLUB_POST").param("clubId", club), login)
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        return JsonPath.read(body, "$.photoId");
    }

    private String club(TestTokens.Login owner) throws Exception {
        String name = "크루" + UUID.randomUUID().toString().substring(0, 6);
        String location = send(post("/clubs").contentType(MediaType.APPLICATION_JSON)
                .content("{\"type\":\"CREW\",\"name\":\"" + name + "\",\"region\":\"SEOUL\"}"), owner)
                .andExpect(status().isCreated()).andReturn().getResponse().getHeader(HttpHeaders.LOCATION);
        return location.substring("/clubs/".length());
    }

    private void join(String club, TestTokens.Login login) {
        jdbc.update("""
                INSERT INTO club_memberships (club_id, user_id, status, role_id, joined_at)
                SELECT c.id, u.id, 'ACTIVE', r.id, now()
                FROM clubs c JOIN club_roles r ON r.club_id = c.id AND r.name = '멤버', users u
                WHERE c.public_id = ?::uuid AND u.public_id = ?
                """, club, login.userPublicId());
    }

    private String state(String photo) {
        return jdbc.queryForObject("SELECT status FROM photos WHERE public_id = ?::uuid", String.class, photo);
    }

    private static String path(String club, String post) {
        return "/clubs/" + club + "/posts/" + post;
    }

    private TestTokens.Login login() {
        return testTokens.login(UserStatus.ACTIVE, ClientType.APP);
    }

    private ResultActions send(AbstractMockHttpServletRequestBuilder<?> request, TestTokens.Login login)
            throws Exception {
        return mockMvc.perform(request.header(HttpHeaders.AUTHORIZATION, "Bearer " + login.accessToken()));
    }

    private static void expect(ResultActions result, int status, String code) throws Exception {
        result.andExpect(status().is(status)).andExpect(jsonPath("$.code").value(code));
    }
}
