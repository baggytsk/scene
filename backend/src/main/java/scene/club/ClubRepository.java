package scene.club;

import jakarta.persistence.LockModeType;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;

/** 지운 동아리는 찾기 · 미리보기 · 링크에서 나오지 않는다 */
public interface ClubRepository extends JpaRepository<Club, Long> {

    Optional<Club> findByPublicIdAndDeletedAtIsNull(UUID publicId);

    /**
     * 동아리 구조(역할 · 가입 설정 · 소유자 · 삭제)와 정보를 바꾸는 쓰기의 첫 읽기 ({@code FOR UPDATE}).
     * 이미 읽은 엔티티를 다시 잠그면 값이 새로 읽히지 않으므로 처음부터 이것으로 읽는다.
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    Optional<Club> findForUpdateByPublicIdAndDeletedAtIsNull(UUID publicId);

    /** 가입 · 승인 · 나가기 · 강퇴의 첫 읽기 ({@code FOR SHARE}). 가입 기본 역할 · 소유자 값이 그 사이 바뀌지 않는다 */
    @Lock(LockModeType.PESSIMISTIC_READ)
    Optional<Club> findForShareByPublicIdAndDeletedAtIsNull(UUID publicId);

    /** 같은 학교에 지우지 않은 같은 이름(대소문자 · 띄어쓰기 무시) 동아리가 있나. clubs_school_name_key와 같은 식. 이름을 고칠 때는 그 동아리를 뺀다 */
    @Query(value = """
            SELECT EXISTS (SELECT 1 FROM clubs
                           WHERE school_id = :schoolId AND deleted_at IS NULL
                             AND id <> :exceptId
                             AND lower(regexp_replace(name, '\\s', '', 'g') COLLATE "C")
                                 = lower(regexp_replace(:name, '\\s', '', 'g') COLLATE "C"))
            """, nativeQuery = true)
    boolean existsActiveNameInSchool(long schoolId, String name, long exceptId);
}
