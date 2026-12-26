package scene.user;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Duration;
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
import scene.TestcontainersConfiguration;
import scene.auth.ClientType;
import scene.photo.InMemoryPhotoStorage;
import scene.photo.PhotoKeys;
import scene.photo.PhotoPurpose;
import scene.photo.PhotoService;
import scene.photo.TestImages;
import scene.support.MutableClock;
import scene.support.TestClockConfiguration;
import scene.support.TestTokens;
import scene.support.TruncateTables;

/** 내 정보 보기 · 프로필 고치기 · 실명. 진짜 토큰 · 필터 체인 · DB, 사진 저장소만 메모리 */
@SpringBootTest
@AutoConfigureMockMvc
@Import({TestcontainersConfiguration.class, TestClockConfiguration.class, TestTokens.class,
        InMemoryPhotoStorage.class})
@TruncateTables
@ExtendWith(MutableClock.Reset.class)
class MeApiTest {

    @Autowired
    MockMvc mockMvc;

    @Autowired
    JdbcTemplate jdbc;

    @Autowired
    MutableClock clock;

    @Autowired
    TestTokens testTokens;

    @Autowired
    PhotoService photoService;

    @Autowired
    InMemoryPhotoStorage storage;

    @AfterEach
    void resetStorage() {
        storage.reset();
    }

    // ── 보기 · 경로 규칙 ──

    @Test
    void 내_정보를_본다() throws Exception {
        TestTokens.Login login = login(UserStatus.ACTIVE);

        mockMvc.perform(get("/me").header(HttpHeaders.AUTHORIZATION, bearer(login)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.publicId").value(login.userPublicId().toString()))
                .andExpect(jsonPath("$.status").value("ACTIVE"))
                .andExpect(jsonPath("$.realName").isEmpty())
                .andExpect(jsonPath("$.realNameEditable").value(true))
                .andExpect(jsonPath("$.profilePhoto").isEmpty())
                .andExpect(jsonPath("$.nicknameChangeableAt").isEmpty())
                .andExpect(jsonPath("$.createdAt").isString());
    }

    @Test
    void 서비스_관리자인지_알려_준다() throws Exception {
        TestTokens.Login login = login(UserStatus.ACTIVE);
        mockMvc.perform(get("/me").header(HttpHeaders.AUTHORIZATION, bearer(login)))
                .andExpect(jsonPath("$.serviceAdmin").value(false));

        jdbc.update("INSERT INTO service_admins (user_id) SELECT id FROM users WHERE public_id = ?",
                login.userPublicId());
        mockMvc.perform(get("/me").header(HttpHeaders.AUTHORIZATION, bearer(login)))
                .andExpect(jsonPath("$.serviceAdmin").value(true));
        // 고친 뒤의 응답도 같다 (앱이 이 응답으로 내 정보를 바꿔 끼운다)
        profile(login, "검수하는사람", null, null).andExpect(jsonPath("$.serviceAdmin").value(true));
    }

    @Test
    void 정지_탈퇴_대기는_보기만_되고_고치기는_403() throws Exception {
        TestTokens.Login suspended = login(UserStatus.SUSPENDED);
        mockMvc.perform(get("/me").header(HttpHeaders.AUTHORIZATION, bearer(suspended))).andExpect(status().isOk());
        expectProblem(profile(suspended, "새이름", null, null), 403, "ACCOUNT_SUSPENDED");
        expectProblem(realName(suspended, "남진"), 403, "ACCOUNT_SUSPENDED");

        TestTokens.Login pending = login(UserStatus.WITHDRAWAL_PENDING);
        mockMvc.perform(get("/me").header(HttpHeaders.AUTHORIZATION, bearer(pending))).andExpect(status().isOk());
        expectProblem(profile(pending, "새이름", null, null), 403, "WITHDRAWAL_PENDING");
    }

    @Test
    void 로그인하지_않으면_401_약관_목록은_200() throws Exception {
        expectProblem(mockMvc.perform(get("/me")), 401, "UNAUTHORIZED");
        mockMvc.perform(get("/terms"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(3))
                .andExpect(jsonPath("$[0].type").value("TERMS_OF_SERVICE"))
                .andExpect(jsonPath("$[0].version").value("2027-01"))
                .andExpect(jsonPath("$[0].url").value("/terms/service"))
                .andExpect(jsonPath("$[0].required").value(true));
    }

    // ── 닉네임 · 소개 ──

    @Test
    void 닉네임은_첫_변경부터_30일에_한_번() throws Exception {
        TestTokens.Login login = login(UserStatus.ACTIVE);

        profile(login, "첫변경", null, null)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.nickname").value("첫변경"))
                .andExpect(jsonPath("$.nicknameChangeableAt").value(
                        clock.instant().plus(MeService.NICKNAME_COOLDOWN).toString()));
        expectProblem(profile(login, "두번째", null, null), 409, "NICKNAME_CHANGE_TOO_SOON");

        // 시계를 30일 옮기면 Access가 만료되므로 바꾼 시각을 앞으로 당긴다
        moveNicknameChangeBack(login, MeService.NICKNAME_COOLDOWN.minusSeconds(1));
        expectProblem(profile(login, "두번째", null, null), 409, "NICKNAME_CHANGE_TOO_SOON");
        moveNicknameChangeBack(login, Duration.ofSeconds(1));
        profile(login, "두번째", null, null).andExpect(jsonPath("$.nickname").value("두번째"));
    }

    @Test
    void 같은_닉네임은_30일을_쓰지_않고_대소문자만_바꾸는_것은_변경이다() throws Exception {
        TestTokens.Login login = login(UserStatus.ACTIVE);
        profile(login, "baggy", null, null).andExpect(status().isOk());
        moveNicknameChangeBack(login, MeService.NICKNAME_COOLDOWN);

        String nickname = nickname(login);
        profile(login, nickname, "소개만", null)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.bio").value("소개만"))
                .andExpect(jsonPath("$.nicknameChangeableAt").isEmpty());

        profile(login, "Baggy", null, null)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.nickname").value("Baggy"))
                .andExpect(jsonPath("$.nicknameChangeableAt").isString());
    }

    @Test
    void 남이_쓰는_닉네임은_대소문자가_달라도_409() throws Exception {
        TestTokens.Login other = login(UserStatus.ACTIVE);
        profile(other, "Baggy", null, null).andExpect(status().isOk());

        expectProblem(profile(login(UserStatus.ACTIVE), "baggy", null, null), 409, "NICKNAME_TAKEN");
    }

    @Test
    void 소개를_비우면_지운다() throws Exception {
        TestTokens.Login login = login(UserStatus.ACTIVE);
        String nickname = nickname(login);
        profile(login, nickname, "춤춰요", null).andExpect(jsonPath("$.bio").value("춤춰요"));

        profile(login, nickname, " ", null).andExpect(jsonPath("$.bio").isEmpty());
        assertThat(jdbc.queryForObject("SELECT bio IS NULL FROM users", Boolean.class)).isTrue();
    }

    // ── 프로필 사진 ──

    @Test
    void 사진을_붙이고_바꾸고_뺀다() throws Exception {
        TestTokens.Login login = login(UserStatus.ACTIVE);
        String nickname = nickname(login);
        UUID first = upload(login);

        profile(login, nickname, null, first)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.profilePhoto.photoId").value(first.toString()))
                .andExpect(jsonPath("$.profilePhoto.url").value(
                        "/" + PhotoKeys.published(first, PhotoKeys.Variant.DISPLAY)))
                .andExpect(jsonPath("$.profilePhoto.thumbUrl").value(
                        "/" + PhotoKeys.published(first, PhotoKeys.Variant.THUMB)));
        assertThat(photoStatus(first)).isEqualTo("IN_USE");
        assertThat(storage.keys()).contains(PhotoKeys.published(first, PhotoKeys.Variant.DISPLAY));

        // 같은 사진을 다시 보내면 그대로
        profile(login, nickname, null, first).andExpect(jsonPath("$.profilePhoto.photoId").value(first.toString()));
        assertThat(photoStatus(first)).isEqualTo("IN_USE");

        UUID second = upload(login);
        profile(login, nickname, null, second)
                .andExpect(jsonPath("$.profilePhoto.photoId").value(second.toString()));
        assertThat(photoStatus(first)).isEqualTo("DELETED");
        assertThat(photoStatus(second)).isEqualTo("IN_USE");

        profile(login, nickname, null, null).andExpect(jsonPath("$.profilePhoto").isEmpty());
        assertThat(photoStatus(second)).isEqualTo("DELETED");
        assertThat(jdbc.queryForObject("SELECT profile_photo_id IS NULL FROM users", Boolean.class)).isTrue();
    }

    @Test
    void 남의_사진이면_400이고_다른_칸도_바뀌지_않는다() throws Exception {
        UUID othersPhoto = upload(login(UserStatus.ACTIVE));
        TestTokens.Login login = login(UserStatus.ACTIVE);
        String before = nickname(login);

        expectProblem(profile(login, "새닉네임", "소개", othersPhoto), 400, "PHOTO_NOT_USABLE");

        assertThat(nickname(login)).isEqualTo(before);
        assertThat(jdbc.queryForObject("SELECT bio IS NULL FROM users WHERE public_id = ?", Boolean.class,
                login.userPublicId())).isTrue();
        assertThat(photoStatus(othersPhoto)).isEqualTo("TEMP");
    }

    // ── 실명 ──

    @Test
    void 실명은_넣고_한_번만_고친다() throws Exception {
        TestTokens.Login login = login(UserStatus.ACTIVE);

        realName(login, "남진").andExpect(status().isOk())
                .andExpect(jsonPath("$.realName").value("남진"))
                .andExpect(jsonPath("$.realNameEditable").value(true));
        realName(login, "남진").andExpect(status().isOk()); // 같은 값은 고친 것이 아니다
        realName(login, "남진이").andExpect(status().isOk())
                .andExpect(jsonPath("$.realName").value("남진이"))
                .andExpect(jsonPath("$.realNameEditable").value(false));

        expectProblem(realName(login, "남진"), 409, "REAL_NAME_LOCKED");
        realName(login, "남진이").andExpect(status().isOk());
    }

    @Test
    void 실명_규칙에_맞지_않으면_400() throws Exception {
        expectProblem(realName(login(UserStatus.ACTIVE), "남진1"), 400, "VALIDATION_FAILED")
                .andExpect(jsonPath("$.errors[0].field").value("realName"));
    }

    // ── 도우미 ──

    private TestTokens.Login login(UserStatus status) {
        return testTokens.login(status, ClientType.APP);
    }

    private static String bearer(TestTokens.Login login) {
        return "Bearer " + login.accessToken();
    }

    @Test
    void 닉네임_미리_보기는_내_것과_빈_것만_쓸_수_있다고_한다() throws Exception {
        TestTokens.Login me = testTokens.login(UserStatus.ACTIVE, ClientType.APP);
        TestTokens.Login other = testTokens.login(UserStatus.ACTIVE, ClientType.APP);
        jdbc.update("UPDATE users SET nickname = 'Baggy' WHERE public_id = ?", other.userPublicId());
        nicknameCheck(me, nickname(me)).andExpect(jsonPath("$.available").value(true));
        nicknameCheck(me, "새이름").andExpect(jsonPath("$.available").value(true));
        nicknameCheck(me, "bAGGY").andExpect(jsonPath("$.available").value(false));
        expectProblem(nicknameCheck(me, "a b"), 400, "VALIDATION_FAILED");
        mockMvc.perform(get("/me/nickname-check").param("nickname", "새이름")).andExpect(status().isUnauthorized());
    }

    private ResultActions nicknameCheck(TestTokens.Login login, String nickname) throws Exception {
        return mockMvc.perform(get("/me/nickname-check").param("nickname", nickname).header(HttpHeaders.AUTHORIZATION, bearer(login)));
    }

    private ResultActions profile(TestTokens.Login login, String nickname, @Nullable String bio,
            @Nullable UUID photoId) throws Exception {
        String body = "{\"nickname\":\"" + nickname + "\""
                + (bio == null ? "" : ",\"bio\":\"" + bio + "\"")
                + (photoId == null ? "" : ",\"photoId\":\"" + photoId + "\"")
                + "}";
        return mockMvc.perform(put("/me/profile").header(HttpHeaders.AUTHORIZATION, bearer(login))
                .contentType(MediaType.APPLICATION_JSON).content(body));
    }

    private ResultActions realName(TestTokens.Login login, String value) throws Exception {
        return mockMvc.perform(put("/me/real-name").header(HttpHeaders.AUTHORIZATION, bearer(login))
                .contentType(MediaType.APPLICATION_JSON).content("{\"realName\":\"" + value + "\"}"));
    }

    private String nickname(TestTokens.Login login) {
        return jdbc.queryForObject("SELECT nickname FROM users WHERE public_id = ?", String.class,
                login.userPublicId());
    }

    private UUID upload(TestTokens.Login login) {
        long userId = jdbc.queryForObject("SELECT id FROM users WHERE public_id = ?", Long.class,
                login.userPublicId());
        return photoService.upload(userId, PhotoPurpose.USER_PROFILE, TestImages.jpeg(40, 20));
    }

    private void moveNicknameChangeBack(TestTokens.Login login, Duration by) {
        jdbc.update("UPDATE users SET nickname_changed_at = nickname_changed_at - make_interval(secs => ?) "
                + "WHERE public_id = ?", (double) by.toSeconds(), login.userPublicId());
    }

    private String photoStatus(UUID photoId) {
        return jdbc.queryForObject("SELECT status FROM photos WHERE public_id = ?", String.class, photoId);
    }

    private static ResultActions expectProblem(ResultActions result, int status, String code) throws Exception {
        return result.andExpect(status().is(status)).andExpect(jsonPath("$.code").value(code));
    }
}
