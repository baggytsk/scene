package scene.photo;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

public interface PhotoRepository extends JpaRepository<Photo, Long> {

    Optional<Photo> findByPublicId(UUID publicId);

    /** 한 사람이 그 시각 뒤에 올린 수 (상태와 상관없이) */
    long countByOwnerUserIdAndCreatedAtAfter(Long ownerUserId, Instant since);
}
