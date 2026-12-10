package scene.club;

import java.util.List;
import java.util.Optional;
import org.springframework.data.repository.Repository;

/**
 * 동아리 안 표라서 조회는 항상 동아리를 함께 받는다. {@code JpaRepository}를 상속하지 않아
 * {@code findById} · {@code findAll}이 없다 (ArchUnit이 확인). 쓰는 메서드만 선언한다.
 */
public interface ClubMembershipRepository extends Repository<ClubMembership, Long> {

    ClubMembership save(ClubMembership membership);

    ClubMembership saveAndFlush(ClubMembership membership);

    Optional<ClubMembership> findByClubIdAndUserId(Long clubId, Long userId);

    List<ClubMembership> findByClubIdAndStatus(Long clubId, MembershipStatus status);

    /** 내 동아리 목록 */
    List<ClubMembership> findByUserIdAndStatus(Long userId, MembershipStatus status);
}
