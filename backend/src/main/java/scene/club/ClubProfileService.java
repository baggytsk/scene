package scene.club;

import jakarta.persistence.EntityManager;
import java.util.Objects;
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
import scene.photo.PhotoPurpose;
import scene.photo.PhotoService;

/**
 * 동아리 소개 고치기 (FN-22). 지역 · 장르 · 소개 · 모집 여부 · 대표 사진을 통째로 바꾼다.
 * 이름 · 학교 · 구분 · 가입 방식은 여기서 바꾸지 않는다.
 */
@Service
public class ClubProfileService {

    private final ClubRepository clubs;
    private final ClubGenreRepository genres;
    private final PhotoService photos;
    private final ClubQueryService query;
    private final EntityManager em;
    private final JdbcClient jdbc;
    private final ClubAccess access;

    ClubProfileService(ClubRepository clubs, ClubGenreRepository genres, PhotoService photos, ClubQueryService query,
            EntityManager em, JdbcClient jdbc, ClubAccess access) {
        this.clubs = clubs;
        this.genres = genres;
        this.photos = photos;
        this.query = query;
        this.em = em;
        this.jdbc = jdbc;
        this.access = access;
    }

    /** 바꿀 값 전부. 입력 규칙은 컨트롤러 요청에서 이미 검사했다 */
    public record Profile(Region region, Set<Genre> genres, @Nullable String intro, boolean recruiting,
            @Nullable UUID coverPhotoId) {
    }

    @RequiresClubPermission(ClubPermission.CLUB_MANAGE)
    @Transactional
    public ClubPreview update(UUID clubId, long userId, Profile input) {
        Club club = clubs.findForUpdateByPublicIdAndDeletedAtIsNull(clubId)
                .orElseThrow(() -> new SceneException(ErrorCode.CLUB_NOT_FOUND));
        access.recheck(club.getId(), userId, ClubPermission.CLUB_MANAGE);

        club.changeRegion(input.region());
        club.describe(input.intro(), input.recruiting());
        jdbc.sql("DELETE FROM club_genres WHERE club_id = :club").param("club", club.getId()).update();
        genres.saveAll(input.genres().stream().map(g -> new ClubGenre(club.getId(), g)).toList());

        // 대표 사진은 마지막에: 같으면 그대로, 다르면 옛 사진을 떼고 새 사진을 붙인다 (photos.md)
        UUID current = club.getCoverPhotoId() == null ? null : photos.publicIdOf(club.getCoverPhotoId());
        if (!Objects.equals(current, input.coverPhotoId())) {
            if (current != null) {
                photos.discardClubCover(club.getId());
            }
            club.changeCoverPhoto(input.coverPhotoId() == null ? null
                    : photos.use(input.coverPhotoId(), userId, PhotoPurpose.CLUB_COVER, null));
        }

        em.flush();
        return query.preview(clubId, userId);
    }
}
