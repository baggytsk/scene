package scene.club;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;

import com.jayway.jsonpath.JsonPath;
import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import scene.TestcontainersConfiguration;
import scene.auth.ClientType;
import scene.common.time.SceneTime;
import scene.support.MutableClock;
import scene.support.TestClockConfiguration;
import scene.support.TestTokens;
import scene.support.TruncateTables;
import scene.user.UserStatus;

/** 권한 하나만 가진 역할이 할 수 있는 일을 표로 고정한다. 표에 없는 일은 403이어야 한다 */
@SpringBootTest
@AutoConfigureMockMvc
@Import({TestcontainersConfiguration.class, TestTokens.class, TestClockConfiguration.class})
@ExtendWith(MutableClock.Reset.class)
@TruncateTables
class PermissionTableTest {

    enum Act {
        WRITE_POST, WRITE_NOTICE, DELETE_OTHERS_POST, DELETE_OTHERS_NOTICE, DELETE_OTHERS_COMMENT, RESERVE,
        APPROVE_SPACE, APPROVE_ITEM, CREATE_SPACE, CREATE_ITEM, HANDLE_JOIN, EDIT_CLUB, CREATE_CATEGORY, ORDER_CATEGORIES,
        ORDER_SPACES, ORDER_ITEMS
    }

    private static final Map<ClubPermission, Set<Act>> ALLOWED = Map.of(
            ClubPermission.POST_WRITE, EnumSet.of(Act.WRITE_POST),
            ClubPermission.RESERVATION_CREATE, EnumSet.of(Act.RESERVE),
            ClubPermission.NOTICE_MANAGE, EnumSet.of(Act.WRITE_NOTICE, Act.DELETE_OTHERS_NOTICE),
            ClubPermission.POST_MANAGE, EnumSet.of(Act.DELETE_OTHERS_POST, Act.DELETE_OTHERS_COMMENT),
            ClubPermission.RESERVATION_APPROVE, EnumSet.of(Act.APPROVE_SPACE, Act.APPROVE_ITEM),
            ClubPermission.RESOURCE_MANAGE, EnumSet.of(Act.CREATE_SPACE, Act.ORDER_SPACES),
            ClubPermission.ITEM_MANAGE, EnumSet.of(Act.CREATE_ITEM, Act.ORDER_ITEMS),
            ClubPermission.MEMBER_MANAGE, EnumSet.of(Act.HANDLE_JOIN),
            ClubPermission.CLUB_MANAGE, EnumSet.of(Act.EDIT_CLUB, Act.CREATE_CATEGORY, Act.ORDER_CATEGORIES));

    @Autowired
    MockMvc mockMvc;

    @Autowired
    JdbcTemplate jdbc;

    @Autowired
    TestTokens testTokens;

    private String club;
    private TestTokens.Login owner;

    @ParameterizedTest
    @EnumSource(ClubPermission.class)
    void 권한_하나로_되는_일은_표와_같다(ClubPermission permission) throws Exception {
        owner = login();
        club = id(send(post("/clubs"), owner, """
                {"type":"CREW","name":"권한표","region":"SEOUL"}"""), "clubId");
        TestTokens.Login member = join("멤버");
        TestTokens.Login holder = holder(permission);

        String space = id(send(post(path("/resources")), owner, spaceJson("연습실")), "resourceId");
        String item = lastPath(send(post(path("/items")), owner, itemJson("스피커")));
        String post = id(send(post(path("/posts")), member, postJson("POST")), "postId");
        String notice = id(send(post(path("/posts")), owner, postJson("NOTICE")), "postId");
        String comment = id(send(post(path("/posts/" + notice + "/comments")), member, "{\"body\":\"댓글\"}"),
                "commentId");
        String booking = id(send(post(path("/reservations")), member, bookingJson(space, 10)), "reservationId");
        String loan = id(send(post(path("/items/" + item + "/reservations")), member, "{\"startsOn\":\""
                + SceneTime.date(MutableClock.BASE).plusDays(1) + "\",\"returnsOn\":\""
                + SceneTime.date(MutableClock.BASE).plusDays(1) + "\"}"), "reservationId");
        TestTokens.Login applicant = login();
        jdbc.update("""
                INSERT INTO club_memberships (club_id, user_id, status, applied_at)
                SELECT id, ?, 'PENDING', ? FROM clubs WHERE public_id = ?::uuid""", userId(applicant),
                java.sql.Timestamp.from(MutableClock.BASE), club);

        Map<Act, Integer> result = new LinkedHashMap<>();
        result.put(Act.WRITE_POST, status(post(path("/posts")), holder, postJson("POST")));
        result.put(Act.WRITE_NOTICE, status(post(path("/posts")), holder, postJson("NOTICE")));
        // 댓글을 먼저: 공지를 지우면 댓글도 찾을 수 없다
        result.put(Act.DELETE_OTHERS_COMMENT,
                status(delete(path("/posts/" + notice + "/comments/" + comment)), holder, null));
        result.put(Act.DELETE_OTHERS_POST, status(delete(path("/posts/" + post)), holder, null));
        result.put(Act.DELETE_OTHERS_NOTICE, status(delete(path("/posts/" + notice)), holder, null));
        result.put(Act.RESERVE, status(post(path("/reservations")), holder, bookingJson(space, 14)));
        result.put(Act.APPROVE_SPACE, status(post(path("/reservations/" + booking + "/approve")), holder, null));
        result.put(Act.APPROVE_ITEM, status(post(path("/reservations/" + loan + "/approve")), holder, null));
        result.put(Act.ORDER_SPACES,
                status(put(path("/resources/order")), holder, "{\"resourceIds\":[\"" + space + "\"]}"));
        result.put(Act.ORDER_ITEMS,
                status(put(path("/items/order")), holder, "{\"itemIds\":[\"" + item + "\"]}"));
        result.put(Act.CREATE_SPACE, status(post(path("/resources")), holder, spaceJson("새 공간")));
        result.put(Act.CREATE_ITEM, status(post(path("/items")), holder, itemJson("마이크")));
        result.put(Act.HANDLE_JOIN,
                status(post(path("/applications/" + applicant.userPublicId() + "/approve")), holder, null));
        result.put(Act.EDIT_CLUB, status(put(path("/profile")), holder, """
                {"region":"SEOUL","genres":["HIPHOP"],"recruiting":true}"""));
        // 만들기보다 먼저: 카테고리가 없는 동아리는 빈 목록이 맞는 순서다
        result.put(Act.ORDER_CATEGORIES, status(put(path("/post-categories/order")), holder, "{\"categoryIds\":[]}"));
        result.put(Act.CREATE_CATEGORY, status(post(path("/post-categories")), holder, "{\"name\":\"후기\"}"));

        Set<Act> allowed = ALLOWED.get(permission);
        assertThat(result).hasSize(Act.values().length);
        assertThat(result).allSatisfy((act, code) -> {
            if (allowed.contains(act)) {
                assertThat(code).as(act + " 됨").isBetween(200, 299);
            } else {
                assertThat(code).as(act + " 안 됨").isEqualTo(403);
            }
        });
    }

    private TestTokens.Login holder(ClubPermission permission) {
        Long role = jdbc.queryForObject("""
                INSERT INTO club_roles (club_id, name) SELECT id, '하나' FROM clubs WHERE public_id = ?::uuid
                RETURNING id""", Long.class, club);
        jdbc.update("INSERT INTO club_role_permissions (role_id, permission) VALUES (?, ?)", role, permission.name());
        return join("하나");
    }

    private TestTokens.Login join(String role) {
        TestTokens.Login login = login();
        jdbc.update("""
                INSERT INTO club_memberships (club_id, user_id, status, role_id, joined_at)
                SELECT c.id, ?, 'ACTIVE', r.id, now() FROM clubs c JOIN club_roles r ON r.club_id = c.id
                WHERE c.public_id = ?::uuid AND r.name = ?""", userId(login), club, role);
        return login;
    }

    private static String spaceJson(String name) {
        return "{\"name\":\"" + name
                + "\",\"approvalMode\":\"APPROVAL\",\"bookingWindowDays\":14,\"returnRecordEnabled\":false}";
    }

    private static String itemJson(String name) {
        return "{\"name\":\"" + name + "\",\"approvalMode\":\"APPROVAL\"}";
    }

    private static String postJson(String kind) {
        return "{\"kind\":\"" + kind + "\",\"title\":\"제목\",\"body\":\"본문\",\"photoIds\":[]}";
    }

    private static String bookingJson(String space, int hour) {
        return "{\"resourceId\":\"" + space + "\",\"startsAt\":\"" + at(hour) + "\",\"endsAt\":\""
                + at(hour + 1) + "\"}";
    }

    private static java.time.Instant at(int hour) {
        return SceneTime.startOf(SceneTime.date(MutableClock.BASE).plusDays(1)).plusSeconds(hour * 3600L);
    }

    private String path(String rest) {
        return "/clubs/" + club + rest;
    }

    private int status(MockHttpServletRequestBuilder request, TestTokens.Login login, String body) throws Exception {
        return perform(request, login, body).getStatus();
    }

    private MockHttpServletResponse send(MockHttpServletRequestBuilder request, TestTokens.Login login, String body)
            throws Exception {
        MockHttpServletResponse response = perform(request, login, body);
        assertThat(response.getStatus()).as(response.getContentAsString()).isBetween(200, 299);
        return response;
    }

    private MockHttpServletResponse perform(MockHttpServletRequestBuilder request, TestTokens.Login login, String body)
            throws Exception {
        request.header(HttpHeaders.AUTHORIZATION, "Bearer " + login.accessToken());
        if (body != null) {
            request.contentType(MediaType.APPLICATION_JSON).content(body);
        }
        return mockMvc.perform(request).andReturn().getResponse();
    }

    private static String id(MockHttpServletResponse response, String field) throws Exception {
        return JsonPath.read(response.getContentAsString(), "$." + field);
    }

    private static String lastPath(MockHttpServletResponse response) {
        String location = response.getHeader(HttpHeaders.LOCATION);
        return UUID.fromString(location.substring(location.lastIndexOf('/') + 1)).toString();
    }

    private TestTokens.Login login() {
        return testTokens.login(UserStatus.ACTIVE, ClientType.APP);
    }

    private long userId(TestTokens.Login login) {
        return jdbc.queryForObject("SELECT id FROM users WHERE public_id = ?", Long.class, login.userPublicId());
    }
}
