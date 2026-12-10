package scene.club;

import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

/** 지운 동아리는 찾기 · 미리보기 · 링크에서 나오지 않는다 */
public interface ClubRepository extends JpaRepository<Club, Long> {

    Optional<Club> findByPublicIdAndDeletedAtIsNull(UUID publicId);

    /** 같은 학교에 지우지 않은 같은 이름(대소문자 무시) 동아리가 있나. clubs_school_name_key와 같은 식 */
    @Query(value = """
            SELECT EXISTS (SELECT 1 FROM clubs
                           WHERE school_id = :schoolId AND deleted_at IS NULL
                             AND lower(name COLLATE "C") = lower(:name COLLATE "C"))
            """, nativeQuery = true)
    boolean existsActiveNameInSchool(long schoolId, String name);
}
