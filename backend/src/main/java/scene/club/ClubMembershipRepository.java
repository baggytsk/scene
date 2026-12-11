package scene.club;

import jakarta.persistence.LockModeType;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.repository.Repository;

/**
 * 동아리 안 표라서 조회는 항상 동아리를 함께 받는다. {@code JpaRepository}를 상속하지 않아
 * {@code findById} · {@code findAll}이 없다 (ArchUnit이 확인). 쓰는 메서드만 선언한다.
 */
public interface ClubMembershipRepository extends Repository<ClubMembership, Long> {

    ClubMembership save(ClubMembership membership);

    ClubMembership saveAndFlush(ClubMembership membership);

    Optional<ClubMembership> findByClubIdAndUserId(Long clubId, Long userId);

    /** 상태 · 역할을 바꾸기 전에 행을 잡는다 ({@code SELECT … FOR UPDATE}) */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    Optional<ClubMembership> findForUpdateByClubIdAndUserId(Long clubId, Long userId);

    /** 여러 명을 함께 잡을 때는 user_id 순으로 (교착 방지) */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    List<ClubMembership> findForUpdateByClubIdAndUserIdInOrderByUserIdAsc(Long clubId, Collection<Long> userIds);

    /** 역할 지우기: 그 역할의 활동 부원을 user_id 순으로 잡는다 */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    List<ClubMembership> findForUpdateByClubIdAndRoleIdOrderByUserIdAsc(Long clubId, Long roleId);

    List<ClubMembership> findByClubIdAndStatus(Long clubId, MembershipStatus status);

    /** 내 동아리 목록 */
    List<ClubMembership> findByUserIdAndStatus(Long userId, MembershipStatus status);
}
