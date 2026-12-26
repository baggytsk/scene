package scene.club;

import jakarta.persistence.EntityManager;
import java.time.Clock;
import java.time.Instant;
import java.util.Comparator;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import scene.common.code.Genre;
import scene.common.code.Region;
import scene.common.error.ErrorCode;
import scene.common.error.SceneException;
import scene.photo.PhotoKeys;
import scene.photo.PhotoPurpose;
import scene.photo.PhotoService;
import scene.photo.PhotoUrls;
import scene.school.School;
import scene.school.SchoolRepository;

/**
 * 동아리 만들기 (FN-2). 서로 가리키는 외래 키라 순서가 정해진 한 트랜잭션이다 (db.md 동아리 만들기).
 * 아직 동아리가 없으므로 동아리 권한 검사가 없다.
 */
@Service
public class ClubCreationService {

    /** 만들 때 생기는 기본 역할 (FN-2). 이름은 동아리가 바꿀 수 있다 */
    static final String MANAGER_ROLE = "운영진";
    static final String MEMBER_ROLE = "멤버";
    static final String VIEWER_ROLE = "뷰어";
    static final Set<ClubPermission> MEMBER_PERMISSIONS =
            EnumSet.of(ClubPermission.POST_WRITE, ClubPermission.RESERVATION_CREATE);

    /** 미뤄 둔 외래 키 검사를 메서드 안에서 돌린다. COMMIT 때 터지면 제약 이름을 code로 바꾸기 전에 다른 예외로 감싸진다 */
    private static final String CHECK_DEFERRED =
            "SET CONSTRAINTS clubs_owner_membership_fkey, clubs_default_join_role_fkey IMMEDIATE";
    /** IMMEDIATE는 트랜잭션 끝까지 남는다. 되돌리지 않으면 같은 트랜잭션의 다음 동아리 만들기가 1단계에서 거부된다 */
    private static final String DEFER_AGAIN =
            "SET CONSTRAINTS clubs_owner_membership_fkey, clubs_default_join_role_fkey DEFERRED";

    private final ClubRepository clubs;
    private final ClubRoleRepository roles;
    private final ClubRolePermissionRepository permissions;
    private final ClubMembershipRepository memberships;
    private final MembershipHistoryRepository history;
    private final ClubGenreRepository genres;
    private final SchoolRepository schools;
    private final PhotoService photos;
    private final PhotoUrls photoUrls;
    private final EntityManager em;
    private final JdbcClient jdbc;
    private final Clock clock;

    ClubCreationService(ClubRepository clubs, ClubRoleRepository roles, ClubRolePermissionRepository permissions,
            ClubMembershipRepository memberships, MembershipHistoryRepository history, ClubGenreRepository genres,
            SchoolRepository schools, PhotoService photos, PhotoUrls photoUrls, EntityManager em, JdbcClient jdbc,
            Clock clock) {
        this.clubs = clubs;
        this.roles = roles;
        this.permissions = permissions;
        this.memberships = memberships;
        this.history = history;
        this.genres = genres;
        this.schools = schools;
        this.photos = photos;
        this.photoUrls = photoUrls;
        this.em = em;
        this.jdbc = jdbc;
        this.clock = clock;
    }

    /** 만들 동아리. 입력 규칙은 컨트롤러 요청에서 이미 검사했다 */
    public record NewClub(ClubType type, String name, @Nullable UUID schoolId, Region region, Set<Genre> genres,
            @Nullable String intro, boolean recruiting, @Nullable UUID coverPhotoId, boolean smallGroup) {
    }

    @Transactional
    public ClubView create(long userId, NewClub input) {
        School school = null;
        if (input.schoolId() != null) {
            school = schools.findByPublicId(input.schoolId())
                    .orElseThrow(() -> new SceneException(ErrorCode.VALIDATION_FAILED));
            // 동시 요청은 clubs_school_name_key 변환이 막는다
            if (clubs.existsActiveNameInSchool(school.getId(), input.name(), 0)) {
                throw new SceneException(ErrorCode.CLUB_NAME_TAKEN);
            }
        }
        Instant now = clock.instant();

        // 1. 동아리 (가입 기본 역할은 4단계까지 비어 있다)
        Club newClub = Club.create(input.type(), input.name(), school == null ? null : school.getId(),
                input.region(), userId);
        newClub.describe(input.intro(), input.recruiting());
        newClub.changeSmallGroup(input.smallGroup());
        Club club = clubs.save(newClub);

        // 2. 기본 역할 3개 + 권한
        ClubRole manager = roles.save(ClubRole.staff(club.getId(), MANAGER_ROLE));
        ClubRole member = roles.save(new ClubRole(club.getId(), MEMBER_ROLE));
        roles.save(new ClubRole(club.getId(), VIEWER_ROLE));
        permissions.saveAll(EnumSet.allOf(ClubPermission.class).stream()
                .map(p -> new ClubRolePermission(manager.getId(), p)).toList());
        permissions.saveAll(MEMBER_PERMISSIONS.stream()
                .map(p -> new ClubRolePermission(member.getId(), p)).toList());

        // 3. 소유자 멤버십 (활동 · 운영진)
        memberships.save(ClubMembership.owner(club.getId(), userId, manager.getId(), now));

        // 4. 가입 기본 역할 = 멤버
        club.changeDefaultJoinRole(member.getId());

        // 5. 첫 기록 · 장르
        history.save(new MembershipHistory(club.getId(), userId, MembershipAction.CREATED, userId, null, manager,
                null));
        genres.saveAll(input.genres().stream().map(g -> new ClubGenre(club.getId(), g)).toList());

        // 6. 미뤄 둔 외래 키를 여기서 검사하고 되돌린다
        em.flush();
        jdbc.sql(CHECK_DEFERRED).update();
        jdbc.sql(DEFER_AGAIN).update();

        // 7. 대표 사진은 다른 검증이 다 끝난 뒤 마지막에 (photos.md)
        if (input.coverPhotoId() != null) {
            club.changeCoverPhoto(photos.use(input.coverPhotoId(), userId, PhotoPurpose.CLUB_COVER, null));
        }
        return view(club, school, input.genres(), input.coverPhotoId());
    }

    private ClubView view(Club club, @Nullable School school, Set<Genre> genreSet, @Nullable UUID coverPhotoId) {
        ClubView.Cover cover = coverPhotoId == null ? null
                : new ClubView.Cover(coverPhotoId, photoUrls.published(coverPhotoId, PhotoKeys.Variant.DISPLAY),
                        photoUrls.published(coverPhotoId, PhotoKeys.Variant.THUMB));
        List<Genre> sorted = genreSet.stream().sorted(Comparator.naturalOrder()).toList();
        return new ClubView(club.getPublicId(), club.getType(), club.getName(),
                school == null ? null : new ClubView.SchoolRef(school.getPublicId(), school.getName()),
                club.getRegion(), sorted, club.getIntro(), club.isRecruiting(), club.getJoinPolicy(), cover,
                club.getCreatedAt(), club.isSmallGroup());
    }
}
