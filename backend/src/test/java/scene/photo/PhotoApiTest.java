package scene.photo;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
import java.time.Duration;
import java.util.UUID;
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
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.transaction.support.TransactionTemplate;
import scene.TestcontainersConfiguration;
import scene.auth.ClientType;
import scene.common.error.ErrorCode;
import scene.common.error.SceneException;
import scene.support.MutableClock;
import scene.support.TestClockConfiguration;
import scene.support.TestTokens;
import scene.support.TruncateTables;
import scene.user.UserStatus;

/** 진짜 필터 체인 · DB로 올리기와 붙이기. 저장소만 메모리 */
@SpringBootTest
@AutoConfigureMockMvc
@Import({TestcontainersConfiguration.class, TestClockConfiguration.class, TestTokens.class,
        InMemoryPhotoStorage.class})
@TruncateTables
@ExtendWith(MutableClock.Reset.class)
class PhotoApiTest {

    @Autowired
    MockMvc mockMvc;

    @Autowired
    JdbcTemplate jdbc;

    @Autowired
    TransactionTemplate tx;

    @Autowired
    MutableClock clock;

    @Autowired
    TestTokens testTokens;

    @Autowired
    InMemoryPhotoStorage storage;

    @Autowired
    PhotoService photoService;

    @AfterEach
    void resetStorage() {
        storage.reset();
    }

    @Test
    void 공개_용도는_temp에_두_벌을_두고_주소_없이_ID만_준다() throws Exception {
        TestTokens.Login login = testTokens.login(UserStatus.ACTIVE, ClientType.APP);

        String body = upload(login, "USER_PROFILE", TestImages.jpeg(40, 20))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.photoId").isString())
                .andExpect(jsonPath("$.url").doesNotExist())
                .andReturn().getResponse().getContentAsString();

        UUID photoId = UUID.fromString(JsonPath.read(body, "$.photoId"));
        assertThat(storage.keys()).containsExactly(
                PhotoKeys.temp(photoId, PhotoKeys.Variant.DISPLAY), PhotoKeys.temp(photoId, PhotoKeys.Variant.THUMB));
        assertThat(jdbc.queryForObject("SELECT status FROM photos WHERE public_id = ?", String.class, photoId))
                .isEqualTo("TEMP");
    }

    @Test
    void CLUB_COVER는_동아리_없이_공개로_올린다() throws Exception {
        TestTokens.Login login = testTokens.login(UserStatus.ACTIVE, ClientType.APP);

        upload(login, "CLUB_COVER", TestImages.jpeg(40, 20)).andExpect(status().isCreated());

        assertThat(jdbc.queryForObject("SELECT visibility || ':' || (club_id IS NULL) FROM photos", String.class))
                .isEqualTo("PUBLIC:true");
    }

    @Test
    void 내부_용도는_동아리가_필요하고_공개_용도는_받지_않으며_물품은_아직_안_받는다() throws Exception {
        TestTokens.Login login = testTokens.login(UserStatus.ACTIVE, ClientType.APP);
        String club = createClub(login);

        expectInvalid(upload(login, "CLUB_POST", TestImages.jpeg(40, 20)));
        expectInvalid(uploadTo(club, login, "USER_PROFILE"));
        expectInvalid(uploadTo(club, login, "CLUB_ITEM"));
        assertThat(storage.keys()).isEmpty();
    }

    @Test
    void 내부_사진은_활동_부원만_올리고_붙이면_내부_경로로만_간다() throws Exception {
        TestTokens.Login login = testTokens.login(UserStatus.ACTIVE, ClientType.APP);
        TestTokens.Login outsider = testTokens.login(UserStatus.ACTIVE, ClientType.APP);
        String club = createClub(login);
        String other = createClub(outsider);

        uploadTo(club, outsider, "CLUB_POST").andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("FORBIDDEN"));
        uploadTo(UUID.randomUUID().toString(), login, "CLUB_POST").andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("CLUB_NOT_FOUND"));
        UUID photo = UUID.fromString(JsonPath.read(uploadTo(club, login, "CLUB_POST")
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString(), "$.photoId"));

        assertNotUsable(photo, userId(login), PhotoPurpose.CLUB_POST, clubId(other));
        assertNotUsable(photo, userId(login), PhotoPurpose.MEMBER_PROFILE, clubId(club));
        tx.execute(s -> photoService.use(photo, userId(login), PhotoPurpose.CLUB_POST, clubId(club)));
        assertThat(storage.keys()).contains(PhotoKeys.internal(photo, PhotoKeys.Variant.DISPLAY),
                PhotoKeys.internal(photo, PhotoKeys.Variant.THUMB)).noneMatch(key -> key.startsWith("public/"));
    }

    @Test
    void 비로그인은_401_정지는_403() throws Exception {
        mockMvc.perform(multipart("/photos").file(file(TestImages.jpeg(40, 20))).param("purpose", "USER_PROFILE"))
                .andExpect(status().isUnauthorized());
        TestTokens.Login suspended = testTokens.login(UserStatus.SUSPENDED, ClientType.APP);
        upload(suspended, "USER_PROFILE", TestImages.jpeg(40, 20))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("ACCOUNT_SUSPENDED"));
        assertThat(storage.keys()).isEmpty();
    }

    @Test
    void jpg_png가_아니면_400() throws Exception {
        TestTokens.Login login = testTokens.login(UserStatus.ACTIVE, ClientType.APP);

        upload(login, "USER_PROFILE", "GIF89a......".getBytes())
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("PHOTO_FORMAT"));
        assertThat(jdbc.queryForObject("SELECT count(*) FROM photos", Long.class)).isZero();
    }

    @Test
    void 한_사람_24시간_50장이면_429_24시간이_지난_것은_세지_않는다() throws Exception {
        TestTokens.Login login = testTokens.login(UserStatus.ACTIVE, ClientType.APP);
        // 붙였다 지운 사진도 센다 (프로필 사진을 계속 바꿔 한도를 피하지 못하게)
        jdbc.update("""
                INSERT INTO photos (owner_user_id, purpose, visibility, status, used_at, width, height, created_at)
                SELECT u.id, 'USER_PROFILE', 'PUBLIC', 'DELETED', ?, 10, 10, ? FROM users u, generate_series(1, 50)
                WHERE u.public_id = ?
                """, java.sql.Timestamp.from(clock.instant()),
                java.sql.Timestamp.from(clock.instant().minus(Duration.ofHours(23))), login.userPublicId());

        upload(login, "USER_PROFILE", TestImages.jpeg(40, 20))
                .andExpect(status().isTooManyRequests())
                .andExpect(jsonPath("$.code").value("TOO_MANY_REQUESTS"));

        jdbc.update("UPDATE photos SET created_at = ?",
                java.sql.Timestamp.from(clock.instant().minus(Duration.ofHours(24)).minusSeconds(1)));
        upload(login, "USER_PROFILE", TestImages.jpeg(40, 20)).andExpect(status().isCreated());
    }

    @Test
    void 저장소가_두_번째에_실패하면_파일도_행도_남지_않는다() throws Exception {
        TestTokens.Login login = testTokens.login(UserStatus.ACTIVE, ClientType.APP);
        storage.failPut(2);

        upload(login, "USER_PROFILE", TestImages.jpeg(40, 20))
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.code").value("SERVICE_UNAVAILABLE"));

        assertThat(storage.keys()).isEmpty();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM photos", Long.class)).isZero();
    }

    @Test
    void photos_밖으로_온_multipart는_415() throws Exception {
        mockMvc.perform(multipart("/auth/refresh").file(file(TestImages.jpeg(40, 20))))
                .andExpect(status().isUnsupportedMediaType())
                .andExpect(jsonPath("$.code").value("UNSUPPORTED_MEDIA_TYPE"));
    }

    @Test
    void 붙이면_IN_USE가_되고_공개_경로에_두_벌이_생긴다() throws Exception {
        TestTokens.Login login = testTokens.login(UserStatus.ACTIVE, ClientType.APP);
        UUID photo = uploaded(login, "USER_PROFILE");
        long owner = userId(login);

        long id = tx.execute(s -> photoService.use(photo, owner, PhotoPurpose.USER_PROFILE, null));

        assertThat(jdbc.queryForObject("SELECT status FROM photos WHERE id = ?", String.class, id)).isEqualTo("IN_USE");
        assertThat(storage.get(PhotoKeys.published(photo, PhotoKeys.Variant.DISPLAY)))
                .isEqualTo(storage.get(PhotoKeys.temp(photo, PhotoKeys.Variant.DISPLAY)));
        assertThat(storage.keys()).contains(PhotoKeys.published(photo, PhotoKeys.Variant.THUMB));
    }

    @Test
    void 같은_사진을_두_번_붙이면_두_번째는_쓸_수_없다() throws Exception {
        TestTokens.Login login = testTokens.login(UserStatus.ACTIVE, ClientType.APP);
        UUID photo = uploaded(login, "USER_PROFILE");
        long owner = userId(login);

        tx.execute(s -> photoService.use(photo, owner, PhotoPurpose.USER_PROFILE, null));

        assertNotUsable(photo, owner, PhotoPurpose.USER_PROFILE, null);
    }

    @Test
    void 남의_사진_다른_용도_동아리가_다른_사진_24시간_지난_사진은_붙지_않는다() throws Exception {
        TestTokens.Login login = testTokens.login(UserStatus.ACTIVE, ClientType.APP);
        TestTokens.Login other = testTokens.login(UserStatus.ACTIVE, ClientType.APP);
        UUID photo = uploaded(login, "USER_PROFILE");
        long owner = userId(login);

        assertNotUsable(photo, userId(other), PhotoPurpose.USER_PROFILE, null);
        assertNotUsable(photo, owner, PhotoPurpose.EVENT, null);
        assertNotUsable(photo, owner, PhotoPurpose.USER_PROFILE, 1L);
        assertNotUsable(UUID.randomUUID(), owner, PhotoPurpose.USER_PROFILE, null);
        clock.advance(Duration.ofHours(24).plusSeconds(1));
        assertNotUsable(photo, owner, PhotoPurpose.USER_PROFILE, null);
        assertThat(storage.keys()).noneMatch(key -> key.startsWith("public/"));
    }

    @Test
    void 붙인_뒤_되돌려지면_TEMP로_남는다() throws Exception {
        TestTokens.Login login = testTokens.login(UserStatus.ACTIVE, ClientType.APP);
        UUID photo = uploaded(login, "USER_PROFILE");
        long owner = userId(login);

        tx.executeWithoutResult(s -> {
            photoService.use(photo, owner, PhotoPurpose.USER_PROFILE, null);
            s.setRollbackOnly();
        });

        assertThat(jdbc.queryForObject("SELECT status FROM photos WHERE public_id = ?", String.class, photo))
                .isEqualTo("TEMP");
    }

    private String createClub(TestTokens.Login login) throws Exception {
        String name = "크루" + UUID.randomUUID().toString().substring(0, 6);
        String location = mockMvc.perform(post("/clubs").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"type\":\"CREW\",\"name\":\"" + name + "\",\"region\":\"SEOUL\"}")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + login.accessToken()))
                .andExpect(status().isCreated()).andReturn().getResponse().getHeader(HttpHeaders.LOCATION);
        return location.substring("/clubs/".length());
    }

    private long clubId(String publicId) {
        return jdbc.queryForObject("SELECT id FROM clubs WHERE public_id = ?", Long.class, UUID.fromString(publicId));
    }

    private ResultActions uploadTo(String club, TestTokens.Login login, String purpose) throws Exception {
        return mockMvc.perform(multipart("/photos").file(file(TestImages.jpeg(40, 20))).param("purpose", purpose)
                .param("clubId", club).header(HttpHeaders.AUTHORIZATION, "Bearer " + login.accessToken()));
    }

    private static void expectInvalid(ResultActions result) throws Exception {
        result.andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));
    }

    private void assertNotUsable(UUID photo, long owner, PhotoPurpose purpose, Long club) {
        assertThatThrownBy(() -> tx.execute(s -> photoService.use(photo, owner, purpose, club)))
                .isInstanceOfSatisfying(SceneException.class,
                        e -> assertThat(e.errorCode()).isEqualTo(ErrorCode.PHOTO_NOT_USABLE));
    }

    private UUID uploaded(TestTokens.Login login, String purpose) throws Exception {
        String body = upload(login, purpose, TestImages.jpeg(40, 20))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        return UUID.fromString(JsonPath.read(body, "$.photoId"));
    }

    private long userId(TestTokens.Login login) {
        return jdbc.queryForObject("SELECT id FROM users WHERE public_id = ?", Long.class, login.userPublicId());
    }

    private ResultActions upload(TestTokens.Login login, String purpose, byte[] bytes) throws Exception {
        return mockMvc.perform(multipart("/photos").file(file(bytes)).param("purpose", purpose)
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + login.accessToken()));
    }

    private static MockMultipartFile file(byte[] bytes) {
        return new MockMultipartFile("file", "photo.jpg", "image/jpeg", bytes);
    }
}
