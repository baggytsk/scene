package scene.club;

import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.repository.Repository;

/**
 * 동아리 안 표라서 조회는 항상 동아리를 함께 받는다. {@code JpaRepository}를 상속하지 않아
 * {@code findById} · {@code findAll}이 없다 (ArchUnit이 확인). 쓰는 메서드만 선언한다.
 */
public interface ClubRoleRepository extends Repository<ClubRole, Long> {

    ClubRole save(ClubRole role);

    ClubRole saveAndFlush(ClubRole role);

    <S extends ClubRole> List<S> saveAll(Iterable<S> roles);

    void delete(ClubRole role);

    void flush();

    /** 함께 쓰는 역할만. 매니저 역할은 번호로 다룰 수 없다 */
    Optional<ClubRole> findByClubIdAndPublicIdAndMemberUserIdIsNull(Long clubId, UUID publicId);

    Optional<ClubRole> findByClubIdAndId(Long clubId, Long id);

    List<ClubRole> findByClubId(Long clubId);
}
