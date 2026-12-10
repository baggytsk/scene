package scene.club;

import java.util.List;
import org.springframework.data.repository.Repository;

/** 동아리 안 표 ({@code JpaRepository}를 상속하지 않음) */
public interface ClubGenreRepository extends Repository<ClubGenre, ClubGenre.Id> {

    <S extends ClubGenre> List<S> saveAll(Iterable<S> genres);

    List<ClubGenre> findByIdClubId(Long clubId);
}
