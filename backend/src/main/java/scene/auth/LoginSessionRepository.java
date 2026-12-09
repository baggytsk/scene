package scene.auth;

import jakarta.persistence.LockModeType;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface LoginSessionRepository extends JpaRepository<LoginSession, Long> {

    /**
     * 회전 · 로그아웃용: 세션 행을 잠가 읽는다. 같은 세션의 요청은 여기서 한 줄로 선다.
     * 회원을 조인하지 않는다 (조인하면 회원 행까지 잠긴다). 처음부터 이 조회로 읽어야 한다:
     * 잠금 없이 먼저 읽은 엔티티는 같은 트랜잭션에서 다시 읽어도 옛 값이 남는다.
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select s from LoginSession s where s.publicId = :publicId")
    Optional<LoginSession> findForUpdate(@Param("publicId") UUID publicId);
}
