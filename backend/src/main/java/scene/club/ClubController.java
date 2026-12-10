package scene.club;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.net.URI;
import java.util.EnumSet;
import java.util.Set;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;
import scene.common.code.Genre;
import scene.common.code.Region;
import scene.common.security.SceneAuthentication;
import scene.user.ProfileText;

/** 동아리 만들기 (FN-2). 활동 회원만 (경로 규칙) */
@RestController
class ClubController {

    private final ClubCreationService creation;

    ClubController(ClubCreationService creation) {
        this.creation = creation;
    }

    @PostMapping("/clubs")
    ResponseEntity<ClubView> create(SceneAuthentication user, @Valid @RequestBody CreateClubRequest body) {
        ClubView club = creation.create(user.userId(), new ClubCreationService.NewClub(body.type(), body.name(),
                body.schoolId(), body.region(), body.genres() == null ? Set.of() : EnumSet.copyOf(body.genres()),
                body.intro(), Boolean.TRUE.equals(body.recruiting()), body.coverPhotoId()));
        return ResponseEntity.created(URI.create("/clubs/" + club.clubId())).body(club);
    }

    /**
     * 이름 · 소개는 NFC · 앞뒤 공백 정리 뒤 검사한다. 이름 길이는 글자(코드 포인트) 수로 센다(DB char_length와 같게).
     * 장르는 Set이라 같은 값을 두 번 보내면 하나로 친다.
     */
    @SchoolMatchesType
    record CreateClubRequest(@NotNull ClubType type,
            @NotNull @Pattern(regexp = "[^\\p{Cntrl}]{2,30}") String name,
            @Nullable UUID schoolId,
            @NotNull Region region,
            @Nullable Set<Genre> genres,
            @Nullable @Size(max = 500) String intro,
            @Nullable Boolean recruiting,
            @Nullable UUID coverPhotoId) {

        CreateClubRequest {
            name = ProfileText.clean(name);
            intro = ProfileText.clean(intro);
        }
    }
}
