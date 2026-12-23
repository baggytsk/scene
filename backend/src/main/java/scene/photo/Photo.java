package scene.photo;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.UUID;
import org.hibernate.annotations.Generated;
import org.jspecify.annotations.Nullable;

/**
 * 사진 한 장의 기록. 파일(줄인 본 · 썸네일)은 저장소에 있고 키는 {@link PhotoKeys}가 만든다.
 * 붙이기(TEMP → IN_USE)는 엔티티가 아니라 조건부 UPDATE 한 번으로 한다 ({@link PhotoService#use}).
 */
@Entity
@Table(name = "photos")
public class Photo {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Generated
    @Column(nullable = false, insertable = false, updatable = false, unique = true)
    private UUID publicId;

    @Column(nullable = false, updatable = false)
    private Long ownerUserId;

    @Column(updatable = false)
    private @Nullable Long clubId;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, updatable = false, length = 20)
    private PhotoPurpose purpose;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, updatable = false, length = 10)
    private PhotoVisibility visibility;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 10)
    private PhotoStatus status;

    @Column(nullable = false, updatable = false)
    private int width;

    @Column(nullable = false, updatable = false)
    private int height;

    @Column(nullable = false, updatable = false)
    private Instant createdAt;

    private @Nullable Instant usedAt;

    protected Photo() {
    }

    /** 공개 사진 (동아리 없음) */
    static Photo publicTemp(long ownerUserId, PhotoPurpose purpose, int width, int height, Instant now) {
        if (purpose.visibility() != PhotoVisibility.PUBLIC) {
            throw new IllegalArgumentException("공개 용도가 아니다: " + purpose);
        }
        Photo photo = new Photo();
        photo.ownerUserId = ownerUserId;
        photo.purpose = purpose;
        photo.visibility = PhotoVisibility.PUBLIC;
        photo.status = PhotoStatus.TEMP;
        photo.width = width;
        photo.height = height;
        photo.createdAt = now;
        return photo;
    }

    /** 동아리 내부 사진 */
    static Photo clubTemp(long ownerUserId, long clubId, PhotoPurpose purpose, int width, int height, Instant now) {
        if (purpose.visibility() != PhotoVisibility.CLUB) {
            throw new IllegalArgumentException("동아리 내부 용도가 아니다: " + purpose);
        }
        Photo photo = new Photo();
        photo.ownerUserId = ownerUserId;
        photo.clubId = clubId;
        photo.purpose = purpose;
        photo.visibility = PhotoVisibility.CLUB;
        photo.status = PhotoStatus.TEMP;
        photo.width = width;
        photo.height = height;
        photo.createdAt = now;
        return photo;
    }

    public Long id() {
        return id;
    }

    public UUID publicId() {
        return publicId;
    }

    public Long ownerUserId() {
        return ownerUserId;
    }

    public @Nullable Long clubId() {
        return clubId;
    }

    public PhotoPurpose purpose() {
        return purpose;
    }

    public PhotoVisibility visibility() {
        return visibility;
    }

    public PhotoStatus status() {
        return status;
    }

    public int width() {
        return width;
    }

    public int height() {
        return height;
    }

    public Instant createdAt() {
        return createdAt;
    }

    public @Nullable Instant usedAt() {
        return usedAt;
    }
}
