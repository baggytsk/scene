package scene.club;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
import java.sql.Timestamp;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Base64;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.AfterEach;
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
import scene.photo.InMemoryPhotoStorage;
import scene.photo.PhotoPurpose;
import scene.photo.PhotoService;
import scene.photo.TestImages;
import scene.support.MutableClock;
import scene.support.MutableClock;
import scene.support.TestClockConfiguration;
import scene.support.TestTokens;
import scene.support.TruncateTables;
import scene.user.UserStatus;

/** 학교 고르기 · 동아리 찾기 · 미리보기 · 소개 고치기 (FN-22). 진짜 토큰 · 필터 체인 · DB, 사진 저장소만 메모리 */
@SpringBootTest
@AutoConfigureMockMvc
@Import({TestcontainersConfiguration.class, TestClockConfiguration.class, TestTokens.class,
        InMemoryPhotoStorage.class})
@ExtendWith(MutableClock.Reset.class)
@TruncateTables
class ClubBrowseApiTest {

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

    // ── 학교 ──

    @Test
    void 학교_목록이_들어_있고_캠퍼스가_나뉜다() throws Exception {
        assertThat(jdbc.queryForObject("SELECT count(*) FROM schools WHERE name NOT LIKE 'T-%'", Integer.class))
                .isGreaterThan(400);

        mockMvc.perform(get("/schools").param("q", "중앙대"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items[*].name").value(org.hamcrest.Matchers.containsInAnyOrder(
                        "중앙대학교 서울캠퍼스", "중앙대학교 안성캠퍼스")))
                .andExpect(jsonPath("$.items[?(@.name == '중앙대학교 안성캠퍼스')].region").value("GYEONGGI"))
                .andExpect(jsonPath("$.items[0].schoolId").isString());
    }

    @Test
    void 학교_검색은_q가_필요하고_특수문자는_글자_그대로다() throws Exception {
        expectProblem(mockMvc.perform(get("/schools")), 400, "MALFORMED_REQUEST");
        expectProblem(mockMvc.perform(get("/schools").param("q", " ")), 400, "VALIDATION_FAILED");
        mockMvc.perform(get("/schools").param("q", "%"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items").isEmpty());
        mockMvc.perform(get("/schools").param("q", "대학"))
                .andExpect(jsonPath("$.items.length()").value(20));
    }

    // ── 찾기 ──

    @Test
    void 찾기는_이름_학교_지역으로_거르고_지운_동아리는_빠진다() throws Exception {
        TestTokens.Login owner = login();
        UUID school = ClubTestSchools.create(jdbc, "T-학교");
        String hype = create(owner, Map.of("type", "CLUB", "name", "Hype 100%", "schoolId", school.toString(),
                "region", "SEOUL", "genres", List.of("POPPING")));
        String crew = create(owner, Map.of("type", "CREW", "name", "부산크루", "region", "BUSAN"));
        String gone = create(owner, Map.of("type", "CREW", "name", "지운크루", "region", "BUSAN"));
        delete(gone);

        mockMvc.perform(get("/clubs"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items.length()").value(2))
                .andExpect(jsonPath("$.items[0].clubId").value(crew))
                .andExpect(jsonPath("$.items[1].clubId").value(hype))
                .andExpect(jsonPath("$.items[1].school.name").value("T-학교"))
                .andExpect(jsonPath("$.items[1].genres").isEmpty())
                .andExpect(jsonPath("$.items[1].allGenres").value(true))
                .andExpect(jsonPath("$.items[1].byAllGenres").value(false))
                .andExpect(jsonPath("$.items[1].memberCount").value(1))
                .andExpect(jsonPath("$.items[1].intro").isEmpty())
                .andExpect(jsonPath("$.total").value(2))
                .andExpect(jsonPath("$.nextCursor").isEmpty());

        mockMvc.perform(get("/clubs").param("q", "hype"))
                .andExpect(jsonPath("$.items[*].clubId").value(org.hamcrest.Matchers.contains(hype)));
        mockMvc.perform(get("/clubs").param("q", "100%"))
                .andExpect(jsonPath("$.items[*].clubId").value(org.hamcrest.Matchers.contains(hype)));
        mockMvc.perform(get("/clubs").param("q", "%크루"))
                .andExpect(jsonPath("$.items").isEmpty());
        mockMvc.perform(get("/clubs").param("school", school.toString()))
                .andExpect(jsonPath("$.items[*].clubId").value(org.hamcrest.Matchers.contains(hype)));
        mockMvc.perform(get("/clubs").param("region", "BUSAN"))
                .andExpect(jsonPath("$.total").value(1))
                .andExpect(jsonPath("$.items[*].clubId").value(org.hamcrest.Matchers.contains(crew)));
        mockMvc.perform(get("/clubs").param("school", UUID.randomUUID().toString()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items").isEmpty());
    }

    @Test
    void 찾기의_낱말은_학교_장르_지역에도_맞고_모두_맞아야_한다() throws Exception {
        TestTokens.Login owner = login();
        UUID school = ClubTestSchools.create(jdbc, "T-한빛대학교");
        String club = create(owner, Map.of("type", "CLUB", "name", "Hype", "schoolId", school.toString(),
                "region", "SEOUL", "genres", List.of("LOCKING")));
        String crew = create(owner, Map.of("type", "CREW", "name", "웨이브", "region", "BUSAN", "genres", List.of("LOCKING")));

        found("한빛대", club);
        found("락킹", crew, club);
        found("Locking", crew, club);
        found("한빛대 락킹", club);
        found("부산 락킹", crew);
        found("한빛대 웨이브");
        found("락");
    }

    @Test
    void 장르로_찾으면_맞는_크루가_먼저이고_올장르_동아리는_뒤에_모인다() throws Exception {
        TestTokens.Login owner = login();
        UUID school = ClubTestSchools.create(jdbc, "T-한빛대학교");
        String crew1 = create(owner, Map.of("type", "CREW", "name", "크루1", "region", "SEOUL", "genres", List.of("LOCKING")));
        String club1 = create(owner, Map.of("type", "CLUB", "name", "동아리1", "schoolId", school.toString(), "region", "SEOUL"));
        String crew2 = create(owner, Map.of("type", "CREW", "name", "크루2", "region", "SEOUL", "genres", List.of("LOCKING")));
        create(owner, Map.of("type", "CREW", "name", "크루3", "region", "SEOUL", "genres", List.of("HOUSE")));
        String club2 = create(owner, Map.of("type", "CLUB", "name", "동아리2", "schoolId", school.toString(), "region", "SEOUL"));
        // 이름에 장르가 있는 동아리는 이름으로 맞은 것이라 앞에 있다
        String named = create(owner, Map.of("type", "CLUB", "name", "락킹 모임", "schoolId", school.toString(), "region", "SEOUL"));

        found("락킹", named, crew2, crew1, club2, club1);
        mockMvc.perform(get("/clubs").param("q", "락킹"))
                .andExpect(jsonPath("$.items[*].byAllGenres")
                        .value(org.hamcrest.Matchers.contains(false, false, false, true, true)));

        // 한 줄씩 넘겨도 묶음 사이에서 빠지거나 겹치지 않는다
        List<String> seen = new ArrayList<>();
        String cursor = null;
        do {
            MockHttpServletRequestBuilder request = get("/clubs").param("q", "락킹").param("size", "1");
            if (cursor != null) {
                request.param("cursor", cursor);
            }
            String body = mockMvc.perform(request).andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
            seen.add(com.jayway.jsonpath.JsonPath.read(body, "$.items[0].clubId"));
            cursor = com.jayway.jsonpath.JsonPath.read(body, "$.nextCursor");
        } while (cursor != null);
        assertThat(seen).containsExactly(named, crew2, crew1, club2, club1);
    }

    /** 찾은 동아리(최신순)와 전체 수 */
    private void found(String q, String... clubIds) throws Exception {
        mockMvc.perform(get("/clubs").param("q", q))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items[*].clubId").value(org.hamcrest.Matchers.equalTo(List.of(clubIds))))
                .andExpect(jsonPath("$.total").value(clubIds.length));
    }

    @Test
    void 커서로_끝까지_넘기면_중복_누락이_없다() throws Exception {
        TestTokens.Login owner = login();
        List<String> made = new ArrayList<>();
        for (int i = 0; i < 5; i++) {
            made.add(create(owner, Map.of("type", "CREW", "name", "크루" + i, "region", "SEOUL")));
        }

        List<String> seen = new ArrayList<>();
        String cursor = null;
        int pages = 0;
        do {
            MockHttpServletRequestBuilder request = get("/clubs").param("size", "2");
            if (cursor != null) {
                request.param("cursor", cursor);
            }
            String body = mockMvc.perform(request).andExpect(status().isOk())
                    .andReturn().getResponse().getContentAsString();
            seen.addAll(JsonPath.read(body, "$.items[*].clubId"));
            // 개수는 첫 페이지에만
            assertThat(JsonPath.<Integer>read(body, "$.total")).isEqualTo(cursor == null ? 5 : null);
            cursor = JsonPath.read(body, "$.nextCursor");
            pages++;
        } while (cursor != null);

        assertThat(pages).isEqualTo(3);
        assertThat(seen).containsExactlyElementsOf(made.reversed());
    }

    @Test
    void 찾기는_최근_활동_순이고_넘기는_사이_활동해도_중복과_누락이_없다() throws Exception {
        TestTokens.Login owner = login();
        List<String> made = new ArrayList<>();
        for (int i = 0; i < 5; i++) {
            made.add(create(owner, Map.of("type", "CREW", "name", "크루" + i, "region", "SEOUL")));
        }
        jdbc.update("UPDATE clubs SET created_at = '2026-01-01T00:00:00Z'");
        jdbc.update("UPDATE clubs SET created_at = '2026-02-01T00:00:00Z' WHERE public_id = ?::uuid", made.get(3));
        wrote(made.get(1), owner, "2026-03-01T00:00:00.123456Z", false);
        wrote(made.get(2), owner, "2026-04-01T00:00:00Z", true); // 지운 글은 세지 않는다
        List<String> order = List.of(made.get(1), made.get(3), made.get(4), made.get(2), made.get(0));

        String first = page(null);
        assertThat(JsonPath.<List<String>>read(first, "$.items[*].clubId")).isEqualTo(order.subList(0, 2));
        assertThat(JsonPath.<String>read(first, "$.items[0].lastActiveAt")).isEqualTo("2026-03-01T00:00:00.123456Z");
        assertThat(JsonPath.<String>read(first, "$.items[1].lastActiveAt")).isEqualTo("2026-02-01T00:00:00Z");

        // 아직 안 본 동아리와 이미 본 동아리에 새 글
        wrote(made.get(0), owner, "2026-12-01T00:00:01Z", false);
        wrote(made.get(3), owner, "2026-12-01T00:00:01Z", false);
        String second = page(JsonPath.read(first, "$.nextCursor"));
        String third = page(JsonPath.read(second, "$.nextCursor"));
        assertThat(JsonPath.<List<String>>read(second, "$.items[*].clubId")).isEqualTo(order.subList(2, 4));
        assertThat(JsonPath.<List<String>>read(third, "$.items[*].clubId")).isEqualTo(order.subList(4, 5));
        assertThat(JsonPath.<String>read(third, "$.nextCursor")).isNull();
    }

    @Test
    void 커서의_시각을_바꿔_지난_활동을_물을_수_없다() throws Exception {
        TestTokens.Login owner = login();
        for (int i = 0; i < 3; i++) {
            create(owner, Map.of("type", "CREW", "name", "크루" + i, "region", "SEOUL"));
        }
        String cursor = JsonPath.read(page(null), "$.nextCursor");
        page(cursor);
        // 첫 8바이트가 첫 페이지를 읽은 시각, 끝 16바이트가 서명
        for (int at : new int[] {3, 10, 20, 47}) {
            byte[] bytes = Base64.getUrlDecoder().decode(cursor);
            bytes[at] ^= 1;
            String forged = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
            expectProblem(mockMvc.perform(get("/clubs").param("cursor", forged)), 400, "VALIDATION_FAILED");
        }
        String unsigned = Base64.getUrlEncoder().withoutPadding()
                .encodeToString(Arrays.copyOf(Base64.getUrlDecoder().decode(cursor), 32));
        expectProblem(mockMvc.perform(get("/clubs").param("cursor", unsigned)), 400, "VALIDATION_FAILED");
    }

    @Test
    void 만든_순서로_넘기던_앞_서버의_커서는_그_순서로_끝까지_넘긴다() throws Exception {
        TestTokens.Login owner = login();
        List<String> made = new ArrayList<>();
        for (int i = 0; i < 4; i++) {
            made.add(create(owner, Map.of("type", "CREW", "name", "크루" + i, "region", "SEOUL")));
        }
        jdbc.update("UPDATE clubs SET created_at = now() + interval '1 day' WHERE public_id = ?::uuid", made.get(0));
        String page = page(new ClubCursor.ByCreation(UUID.fromString(made.get(3))).encode());
        assertThat(JsonPath.<List<String>>read(page, "$.items[*].clubId")).containsExactly(made.get(2), made.get(1));
        page = page(JsonPath.read(page, "$.nextCursor"));
        assertThat(JsonPath.<List<String>>read(page, "$.items[*].clubId")).containsExactly(made.get(0));
    }

    private String page(String cursor) throws Exception {
        MockHttpServletRequestBuilder request = get("/clubs").param("size", "2");
        if (cursor != null) {
            request.param("cursor", cursor);
        }
        return mockMvc.perform(request).andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
    }

    private void wrote(String club, TestTokens.Login author, String at, boolean deleted) {
        jdbc.update("""
                INSERT INTO posts (club_id, kind, author_user_id, title, body, created_at, deleted_at, deleted_by_user_id)
                SELECT id, 'POST', ?, 'a', 'a', ?::timestamptz, CASE WHEN ? THEN now() END, CASE WHEN ? THEN ? END
                FROM clubs WHERE public_id = ?::uuid
                """, userId(author), at, deleted, deleted, userId(author), club);
    }

    @Test
    void 목록의_소개는_앞_120자만이고_글자를_반으로_자르지_않는다() throws Exception {
        String intro = "가".repeat(119) + "🕺" + "나".repeat(50);
        create(login(), Map.of("type", "CREW", "name", "크루", "region", "SEOUL", "intro", intro));
        mockMvc.perform(get("/clubs"))
                .andExpect(jsonPath("$.items[0].intro").value("가".repeat(119) + "🕺"));
    }

    @Test
    void 잘못된_커서와_크기는_400() throws Exception {
        expectProblem(mockMvc.perform(get("/clubs").param("cursor", "!!!")), 400, "VALIDATION_FAILED");
        expectProblem(mockMvc.perform(get("/clubs").param("cursor", "AAAA")), 400, "VALIDATION_FAILED");
        expectProblem(mockMvc.perform(get("/clubs").param("cursor", "A".repeat(64))), 400, "VALIDATION_FAILED");
        expectProblem(mockMvc.perform(get("/clubs").param("size", "0")), 400, "VALIDATION_FAILED");
        expectProblem(mockMvc.perform(get("/clubs").param("size", "51")), 400, "VALIDATION_FAILED");
    }

    // ── 미리보기 ──

    @Test
    void 미리보기는_비로그인에_내_가입_상태가_없고_공유_캐시에_두지_않는다() throws Exception {
        TestTokens.Login owner = login();
        String club = create(owner, Map.of("type", "CREW", "name", "크루A", "region", "SEOUL", "intro", "소개"));

        mockMvc.perform(get("/clubs/" + club))
                .andExpect(status().isOk())
                .andExpect(header().string(HttpHeaders.CACHE_CONTROL,
                        org.hamcrest.Matchers.containsString("private")))
                .andExpect(jsonPath("$.name").value("크루A"))
                .andExpect(jsonPath("$.intro").value("소개"))
                .andExpect(jsonPath("$.memberCount").value(1))
                .andExpect(jsonPath("$.myMembership").isEmpty())
                // 비로그인에게 보이는 칸을 고정한다: 칸이 늘면 공개해도 되는지 보고 여기에 더한다
                .andExpect(jsonPath("$.keys()").value(org.hamcrest.Matchers.containsInAnyOrder("clubId", "type", "name",
                        "school", "region", "genres", "allGenres", "intro", "recruiting", "joinPolicy", "coverPhoto", "createdAt",
                        "memberCount", "myMembership", "shareUrl", "practiceTimes")));

        authed(get("/clubs/" + club), owner)
                .andExpect(jsonPath("$.myMembership.status").value("ACTIVE"));
    }

    @Test
    void 신청_대기는_30일_안에만_보이고_끝난_멤버십은_없다() throws Exception {
        TestTokens.Login owner = login();
        String club = create(owner, Map.of("type", "CREW", "name", "크루A", "region", "SEOUL"));
        TestTokens.Login waiting = login();
        TestTokens.Login expired = login();
        TestTokens.Login left = login();
        apply(club, waiting, MutableClock.BASE.minus(Duration.ofDays(29)));
        apply(club, expired, MutableClock.BASE.minus(Duration.ofDays(31)));
        apply(club, left, MutableClock.BASE);
        jdbc.update("UPDATE club_memberships SET status = 'INACTIVE', end_reason = 'KICKED' WHERE user_id = ?",
                userId(left));

        authed(get("/clubs/" + club), waiting).andExpect(jsonPath("$.myMembership.status").value("PENDING"))
                .andExpect(jsonPath("$.myMembership.appliedAt")
                        .value(MutableClock.BASE.minus(Duration.ofDays(29)).toString()));
        authed(get("/clubs/" + club), owner).andExpect(jsonPath("$.myMembership.status").value("ACTIVE"))
                .andExpect(jsonPath("$.myMembership.appliedAt").isEmpty());
        authed(get("/clubs/" + club), expired).andExpect(jsonPath("$.myMembership").isEmpty());
        authed(get("/clubs/" + club), left).andExpect(jsonPath("$.myMembership").isEmpty());
        mockMvc.perform(get("/clubs/" + club)).andExpect(jsonPath("$.memberCount").value(1));
    }

    @Test
    void 지운_동아리와_없는_동아리는_404() throws Exception {
        String club = create(login(), Map.of("type", "CREW", "name", "크루A", "region", "SEOUL"));
        delete(club);
        expectProblem(mockMvc.perform(get("/clubs/" + club)), 404, "CLUB_NOT_FOUND");
        expectProblem(mockMvc.perform(get("/clubs/" + UUID.randomUUID())), 404, "CLUB_NOT_FOUND");
    }

    // ── 소개 고치기 ──

    @Test
    void 운영진은_지역_장르_소개_모집을_통째로_바꾼다() throws Exception {
        TestTokens.Login owner = login();
        String club = create(owner, Map.of("type", "CREW", "name", "크루A", "region", "SEOUL",
                "genres", List.of("POPPING"), "intro", "옛 소개"));

        update(owner, club, profile("BUSAN", List.of("BREAKING"), "새 소개", true, null))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.region").value("BUSAN"))
                .andExpect(jsonPath("$.genres.length()").value(1))
                .andExpect(jsonPath("$.genres[0]").value("BREAKING"))
                .andExpect(jsonPath("$.intro").value("새 소개"))
                .andExpect(jsonPath("$.recruiting").value(true))
                .andExpect(jsonPath("$.myMembership.status").value("ACTIVE"));

        update(owner, club, profile("BUSAN", List.of(), null, false, null))
                .andExpect(jsonPath("$.genres").isEmpty())
                .andExpect(jsonPath("$.intro").isEmpty());
        assertThat(jdbc.queryForObject("SELECT count(*) FROM club_genres", Integer.class)).isZero();
        expectProblem(update(owner, club, profile("BUSAN", List.of("BREAKING", "HOUSE"), null, false, null)),
                400, "VALIDATION_FAILED");
        expectProblem(update(owner, club, profile("BUSAN", List.of("ALL"), null, false, null)), 400, "VALIDATION_FAILED");
    }

    @Test
    void 동아리는_장르를_무엇으로_보내도_올장르다() throws Exception {
        TestTokens.Login owner = login();
        UUID school = ClubTestSchools.create(jdbc, "T-한빛대학교");
        String club = create(owner, Map.of("type", "CLUB", "name", "Hype", "schoolId", school.toString(), "region", "SEOUL"));

        for (List<String> genres : List.of(List.of("ALL"), List.of("BREAKING", "HOUSE"), List.<String>of())) {
            update(owner, club, profile("SEOUL", genres, null, false, null))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.genres").isEmpty())
                    .andExpect(jsonPath("$.allGenres").value(true));
        }
        assertThat(jdbc.queryForObject("SELECT count(*) FROM club_genres", Integer.class)).isZero();
    }

    @Test
    void 대표_사진을_바꾸면_옛_사진은_올린_사람과_상관없이_지움_표시() throws Exception {
        TestTokens.Login owner = login();
        UUID first = upload(owner);
        String club = create(owner, Map.of("type", "CREW", "name", "크루A", "region", "SEOUL",
                "coverPhotoId", first.toString()));
        TestTokens.Login manager = login();
        joinAs(club, manager, ClubCreationService.MANAGER_ROLE);

        // 같은 사진은 그대로
        update(owner, club, profile("SEOUL", List.of(), null, false, first))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.coverPhoto.photoId").value(first.toString()));
        assertThat(photoStatus(first)).isEqualTo("IN_USE");

        // 다른 운영진이 바꾸면 소유자가 올린 옛 사진도 지움 표시
        UUID second = upload(manager);
        update(manager, club, profile("SEOUL", List.of(), null, false, second))
                .andExpect(jsonPath("$.coverPhoto.photoId").value(second.toString()));
        assertThat(photoStatus(first)).isEqualTo("DELETED");
        assertThat(photoStatus(second)).isEqualTo("IN_USE");

        // 빼기
        update(owner, club, profile("SEOUL", List.of(), null, false, null))
                .andExpect(jsonPath("$.coverPhoto").isEmpty());
        assertThat(photoStatus(second)).isEqualTo("DELETED");
    }

    @Test
    void 남의_사진이면_400이고_아무것도_바뀌지_않는다() throws Exception {
        TestTokens.Login owner = login();
        String club = create(owner, Map.of("type", "CREW", "name", "크루A", "region", "SEOUL"));
        UUID others = upload(login());

        expectProblem(update(owner, club, profile("BUSAN", List.of(), null, true, others)), 400,
                "PHOTO_NOT_USABLE");
        mockMvc.perform(get("/clubs/" + club))
                .andExpect(jsonPath("$.region").value("SEOUL"))
                .andExpect(jsonPath("$.recruiting").value(false));
    }

    @Test
    void 권한이_없으면_403_지운_동아리는_404_비로그인은_401() throws Exception {
        TestTokens.Login owner = login();
        String club = create(owner, Map.of("type", "CREW", "name", "크루A", "region", "SEOUL"));
        TestTokens.Login member = login();
        joinAs(club, member, ClubCreationService.MEMBER_ROLE);
        Map<String, Object> body = profile("BUSAN", List.of(), null, true, null);

        expectProblem(update(member, club, body), 403, "FORBIDDEN");
        expectProblem(update(login(), club, body), 403, "FORBIDDEN");
        expectProblem(mockMvc.perform(put("/clubs/" + club + "/profile")
                .contentType(MediaType.APPLICATION_JSON).content(ClubApiTest.json(body))), 401, "UNAUTHORIZED");
        delete(club);
        expectProblem(update(owner, club, body), 404, "CLUB_NOT_FOUND");
    }

    @Test
    void 필수_값이_빠지면_400() throws Exception {
        TestTokens.Login owner = login();
        String club = create(owner, Map.of("type", "CREW", "name", "크루A", "region", "SEOUL"));
        Map<String, Object> body = new HashMap<>(profile("SEOUL", List.of(), null, true, null));
        body.remove("genres");
        expectProblem(update(owner, club, body), 400, "VALIDATION_FAILED");
    }

    // ── 도우미 ──

    private TestTokens.Login login() {
        return testTokens.login(UserStatus.ACTIVE, ClientType.APP);
    }

    private String create(TestTokens.Login login, Map<String, Object> body) throws Exception {
        String location = authed(post("/clubs").contentType(MediaType.APPLICATION_JSON)
                .content(ClubApiTest.json(body)), login)
                .andExpect(status().isCreated())
                .andReturn().getResponse().getHeader(HttpHeaders.LOCATION);
        return location.substring("/clubs/".length());
    }

    private ResultActions update(TestTokens.Login login, String club, Map<String, Object> body) throws Exception {
        return authed(put("/clubs/" + club + "/profile").contentType(MediaType.APPLICATION_JSON)
                .content(ClubApiTest.json(body)), login);
    }

    private static Map<String, Object> profile(String region, List<String> genres, @Nullable String intro,
            boolean recruiting, @Nullable UUID coverPhotoId) {
        Map<String, Object> body = new HashMap<>();
        body.put("region", region);
        body.put("genres", genres);
        body.put("intro", intro);
        body.put("recruiting", recruiting);
        body.put("coverPhotoId", coverPhotoId == null ? null : coverPhotoId.toString());
        return body;
    }

    private ResultActions authed(MockHttpServletRequestBuilder request, TestTokens.Login login) throws Exception {
        return mockMvc.perform(request.header(HttpHeaders.AUTHORIZATION, "Bearer " + login.accessToken()));
    }

    private void delete(String club) {
        jdbc.update("UPDATE clubs SET deleted_at = now(), owner_user_id = NULL, owner_status = NULL "
                + "WHERE public_id = ?::uuid", club);
    }

    private void apply(String club, TestTokens.Login login, java.time.Instant appliedAt) {
        jdbc.update("""
                INSERT INTO club_memberships (club_id, user_id, status, applied_at)
                SELECT id, ?, 'PENDING', ? FROM clubs WHERE public_id = ?::uuid
                """, userId(login), Timestamp.from(appliedAt), club);
    }

    private void joinAs(String club, TestTokens.Login login, String roleName) {
        jdbc.update("""
                INSERT INTO club_memberships (club_id, user_id, status, role_id, joined_at)
                SELECT c.id, ?, 'ACTIVE', r.id, now() FROM clubs c JOIN club_roles r ON r.club_id = c.id
                WHERE c.public_id = ?::uuid AND r.name = ?
                """, userId(login), club, roleName);
    }

    private String photoStatus(UUID photo) {
        return jdbc.queryForObject("SELECT status FROM photos WHERE public_id = ?", String.class, photo);
    }

    private long userId(TestTokens.Login login) {
        return jdbc.queryForObject("SELECT id FROM users WHERE public_id = ?", Long.class, login.userPublicId());
    }

    private UUID upload(TestTokens.Login login) {
        return photoService.upload(userId(login), PhotoPurpose.CLUB_COVER, TestImages.jpeg(40, 20));
    }

    private static ResultActions expectProblem(ResultActions result, int status, String code) throws Exception {
        return result.andExpect(status().is(status)).andExpect(jsonPath("$.code").value(code));
    }
}
