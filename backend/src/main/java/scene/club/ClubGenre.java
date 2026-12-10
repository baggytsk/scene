package scene.club;

import jakarta.persistence.Column;
import jakarta.persistence.Embeddable;
import jakarta.persistence.EmbeddedId;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.PostLoad;
import jakarta.persistence.PostPersist;
import jakarta.persistence.Table;
import jakarta.persistence.Transient;
import java.util.Objects;
import org.springframework.data.domain.Persistable;
import scene.common.code.Genre;

/** 동아리의 장르 하나. {@link Persistable}로 save()가 merge(추가 SELECT)로 가지 않게 한다 ({@link ClubRolePermission}과 같음) */
@Entity
@Table(name = "club_genres")
public class ClubGenre implements Persistable<ClubGenre.Id> {

    @EmbeddedId
    private Id id;

    @Transient
    private boolean isNew = true;

    protected ClubGenre() {
    }

    public ClubGenre(Long clubId, Genre genre) {
        this.id = new Id(clubId, genre);
    }

    @Override
    public Id getId() {
        return id;
    }

    public Genre getGenre() {
        return id.genre;
    }

    @Override
    public boolean isNew() {
        return isNew;
    }

    @PostLoad
    @PostPersist
    void markNotNew() {
        this.isNew = false;
    }

    @Embeddable
    public static class Id {

        @Column(nullable = false)
        private Long clubId;

        @Enumerated(EnumType.STRING)
        @Column(nullable = false, length = 20)
        private Genre genre;

        protected Id() {
        }

        public Id(Long clubId, Genre genre) {
            this.clubId = clubId;
            this.genre = genre;
        }

        @Override
        public boolean equals(Object o) {
            return o instanceof Id other && Objects.equals(clubId, other.clubId) && genre == other.genre;
        }

        @Override
        public int hashCode() {
            return Objects.hash(clubId, genre);
        }
    }
}
