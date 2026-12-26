package scene.club;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.net.URI;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import scene.common.code.Genre;
import scene.common.code.Region;
import scene.common.error.ErrorCode;
import scene.common.error.SceneException;
import scene.common.moderation.CleanText;
import scene.common.security.SceneAuthentication;
import scene.user.ProfileText;

/** 동아리 만들기 (FN-2) · 찾기 · 미리보기 · 소개 고치기 (FN-22) */
@RestController
class ClubController {

    /** 2~30자(코드 포인트), 제어 문자 없음 */
    static final String NAME = "[^\\p{Cntrl}]{2,30}";

    private final ClubCreationService creation;
    private final ClubQueryService query;
    private final ClubProfileService profile;
    private final ClubNameService names;

    ClubController(ClubCreationService creation, ClubQueryService query, ClubProfileService profile,
            ClubNameService names) {
        this.creation = creation;
        this.query = query;
        this.profile = profile;
        this.names = names;
    }

    @PostMapping("/clubs")
    ResponseEntity<ClubView> create(SceneAuthentication user, @Valid @RequestBody CreateClubRequest body) {
        ClubView club = creation.create(user.userId(), new ClubCreationService.NewClub(body.type(), body.name(),
                body.schoolId(), body.region(), clubGenres(body.genres()),
                body.intro(), Boolean.TRUE.equals(body.recruiting()), body.coverPhotoId(),
                Boolean.TRUE.equals(body.smallGroup())));
        return ResponseEntity.created(URI.create("/clubs/" + club.clubId())).body(club);
    }

    /** 찾기: 지운 동아리 빼고 최신순. 커서는 앞 응답의 {@code nextCursor}를 그대로 */
    @GetMapping("/clubs")
    ClubSummary.Page search(@RequestParam(required = false) @Nullable @Size(max = 30) String q,
            @RequestParam(required = false) @Nullable UUID school,
            @RequestParam(required = false) @Nullable Region region,
            @RequestParam(required = false) @Nullable @Size(max = 64) String cursor,
            @RequestParam(defaultValue = "20") @Min(1) @Max(50) int size) {
        return query.search(new ClubQueryService.Search(ProfileText.clean(q), school, region, cursor, size));
    }

    /** 만들거나 이름을 고치기 전에 같은 이름이 있는지. 마지막 판정은 저장할 때 */
    @GetMapping("/clubs/name-check")
    ClubNameService.NameCheck checkName(@RequestParam @Size(max = 30) String name,
            @RequestParam(required = false) @Nullable UUID schoolId,
            @RequestParam(required = false) @Nullable UUID exceptClubId) {
        String cleaned = ProfileText.clean(name);
        return cleaned == null ? new ClubNameService.NameCheck(false, List.of())
                : names.check(cleaned, schoolId, exceptClubId);
    }

    /** 소유자만, 30일에 한 번. 넘으면 409와 다시 바꿀 수 있는 때({@code changeableAt}) */
    @PutMapping("/clubs/{clubId}/name")
    ClubPreview rename(SceneAuthentication user, @PathVariable UUID clubId, @Valid @RequestBody ClubNameRequest body) {
        return names.rename(clubId, user.userId(), body.name());
    }

    /** 미리보기. 로그인 여부에 따라 내 가입 상태가 달라 공유 캐시에 두지 않는다 */
    @GetMapping("/clubs/{clubId}")
    ResponseEntity<ClubPreview> preview(@Nullable SceneAuthentication user, @PathVariable UUID clubId) {
        return ResponseEntity.ok()
                .cacheControl(CacheControl.noCache().cachePrivate())
                .body(query.preview(clubId, user == null ? null : user.userId()));
    }

    record ClubNameRequest(@NotNull @Pattern(regexp = NAME) @CleanText String name) {

        ClubNameRequest {
            name = ProfileText.clean(name);
        }
    }

    /** 올장르는 행사에만 쓴다 */
    private static Set<Genre> clubGenres(@Nullable Set<Genre> genres) {
        if (genres == null || genres.isEmpty()) {
            return EnumSet.noneOf(Genre.class);
        }
        if (genres.contains(Genre.ALL)) {
            throw new SceneException(ErrorCode.VALIDATION_FAILED);
        }
        return EnumSet.copyOf(genres);
    }

    /** 소개 고치기: 통째로 바꾼다. 대표 사진을 빼려면 {@code coverPhotoId}를 비운다 */
    @PutMapping("/clubs/{clubId}/profile")
    ClubPreview updateProfile(SceneAuthentication user, @PathVariable UUID clubId,
            @Valid @RequestBody UpdateProfileRequest body) {
        return profile.update(clubId, user.userId(), new ClubProfileService.Profile(body.region(),
                clubGenres(body.genres()),
                body.intro(), body.recruiting(), body.coverPhotoId(), body.smallGroup(), body.practiceTimes()));
    }

    /**
     * 나중에 더하는 필드는 빠지면 지금 값을 그대로 두는 선택 필드로 둔다 (업데이트하지 않은 앱이 빈 값으로 지우지 않게).
     */
    record UpdateProfileRequest(@NotNull Region region,
            @NotNull Set<Genre> genres,
            @Nullable @Size(max = 500) @CleanText String intro,
            @NotNull Boolean recruiting,
            @Nullable UUID coverPhotoId,
            @Nullable Boolean smallGroup,
            @Nullable @Size(max = 14) List<@NotNull @Valid PracticeTime> practiceTimes) {

        UpdateProfileRequest {
            intro = ProfileText.clean(intro);
        }
    }

    /**
     * 이름 · 소개는 NFC · 앞뒤 공백 정리 뒤 검사한다. 이름 길이는 글자(코드 포인트) 수로 센다(DB char_length와 같게).
     * 장르는 Set이라 같은 값을 두 번 보내면 하나로 친다.
     */
    @SchoolMatchesType
    record CreateClubRequest(@NotNull ClubType type,
            @NotNull @Pattern(regexp = NAME) @CleanText String name,
            @Nullable UUID schoolId,
            @NotNull Region region,
            @Nullable Set<Genre> genres,
            @Nullable @Size(max = 500) @CleanText String intro,
            @Nullable Boolean recruiting,
            @Nullable UUID coverPhotoId,
            @Nullable Boolean smallGroup) {

        CreateClubRequest {
            name = ProfileText.clean(name);
            intro = ProfileText.clean(intro);
        }
    }
}
