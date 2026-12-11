package scene.club;

import java.util.List;
import org.springframework.data.repository.Repository;

/** 동아리 안 표. 덧붙이기와 한 부원의 이력 조회만 둔다 ({@code JpaRepository}를 상속하지 않음, ArchUnit이 확인) */
public interface MembershipHistoryRepository extends Repository<MembershipHistory, Long> {

    MembershipHistory save(MembershipHistory history);

    MembershipHistory saveAndFlush(MembershipHistory history);

    <S extends MembershipHistory> List<S> saveAll(Iterable<S> histories);

    List<MembershipHistory> findByClubIdAndUserIdOrderByCreatedAtAsc(Long clubId, Long userId);
}
