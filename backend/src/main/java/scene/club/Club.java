package scene.club;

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
import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.Generated;
import org.hibernate.annotations.UpdateTimestamp;
import org.jspecify.annotations.Nullable;
import scene.common.code.Region;

/**
 * 동아리 · 크루 (ADR-002 · FN-2). 행은 지우지 않는다. 삭제하면 {@link #deletedAt}을 채우고 소유자를 비운다.
 *
 * <p>외래 키 열은 연관이 아니라 {@code Long}으로 둔다.
 * 소유자 · 가입 기본 역할 외래 키는 지연(DEFERRABLE) 검사라, 이 값을 바꾸는 메서드는
 * flush 뒤 {@code SET CONSTRAINTS … IMMEDIATE}로 끝낸다.
 */
@Entity
@Table(name = "clubs")
public class Club {

    /** 소유자 외래 키에 상태까지 넣으려고 두는 값. 소유자 멤버십은 항상 활동 중이다 */
    private static final String OWNER_STATUS_ACTIVE = "ACTIVE";

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Generated
    @Column(nullable = false, insertable = false, updatable = false, unique = true)
    private UUID publicId;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 10)
    private ClubType type;

    @Column(nullable = false, length = 30)
    private String name;

    private Long schoolId;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private Region region;

    @Column(length = 500)
    private String intro;

    @Column(nullable = false)
    private boolean recruiting;

    /** 소모임 표시. 학교가 있으면 동아리, 없으면 크루 구분을 함께 갖는다 */
    @Column(nullable = false)
    private boolean smallGroup;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 10)
    private JoinPolicy joinPolicy;

    /** 동아리를 만드는 트랜잭션 안에서만 비어 있다 */
    private Long defaultJoinRoleId;

    private Long ownerUserId;

    @Column(length = 10)
    private String ownerStatus;

    /** 대표 사진 (공개 사진). 비어 있으면 없음 */
    private Long coverPhotoId;

    private Instant deletedAt;

    @CreationTimestamp
    @Column(nullable = false, updatable = false)
    private Instant createdAt;

    @UpdateTimestamp
    @Column(nullable = false)
    private Instant updatedAt;

    protected Club() {
    }

    private Club(ClubType type, String name, Long schoolId, Region region, Long ownerUserId) {
        this.type = type;
        this.name = name;
        this.schoolId = schoolId;
        this.region = region;
        this.recruiting = false;
        this.joinPolicy = JoinPolicy.APPROVAL;
        this.ownerUserId = ownerUserId;
        this.ownerStatus = OWNER_STATUS_ACTIVE;
    }

    /** 생성 1단계. 역할 · 소유자 멤버십 · 가입 기본 역할은 같은 트랜잭션에서 이어서 만든다 */
    public static Club create(ClubType type, String name, Long schoolId, Region region, Long ownerUserId) {
        return new Club(type, name, schoolId, region, ownerUserId);
    }

    /** 소개 · 모집 여부 (만들 때는 선택 값) */
    public void describe(@Nullable String intro, boolean recruiting) {
        this.intro = intro;
        this.recruiting = recruiting;
    }

    public void changeSmallGroup(boolean smallGroup) {
        this.smallGroup = smallGroup;
    }

    public void rename(String name) {
        this.name = name;
    }

    public void changeRegion(Region region) {
        this.region = region;
    }

    public void changeCoverPhoto(@Nullable Long photoId) {
        this.coverPhotoId = photoId;
    }

    public void changeJoinPolicy(JoinPolicy joinPolicy) {
        this.joinPolicy = joinPolicy;
    }

    /** 소유자 넘기기. 받는 사람의 활동 멤버십은 지연 외래 키가 확인한다 */
    public void transferOwner(Long userId) {
        this.ownerUserId = userId;
    }

    /**
     * 동아리 삭제 (소유자 혼자일 때). 소유자 칸을 비워 원래 소유자가 묶이지 않게 하고(원래 소유자는 이력에),
     * 대표 사진 칸도 비운다(사진은 부르는 쪽이 먼저 지움 표시).
     */
    public void delete(Instant now) {
        this.deletedAt = now;
        this.ownerUserId = null;
        this.ownerStatus = null;
        this.coverPhotoId = null;
    }

    /** 생성 4단계 · 가입 기본 역할 바꾸기 */
    public void changeDefaultJoinRole(Long roleId) {
        this.defaultJoinRoleId = roleId;
    }

    public Long getId() {
        return id;
    }

    public UUID getPublicId() {
        return publicId;
    }

    public ClubType getType() {
        return type;
    }

    public String getName() {
        return name;
    }

    public Long getSchoolId() {
        return schoolId;
    }

    public Region getRegion() {
        return region;
    }

    public String getIntro() {
        return intro;
    }

    public boolean isSmallGroup() {
        return smallGroup;
    }

    public boolean isRecruiting() {
        return recruiting;
    }

    public JoinPolicy getJoinPolicy() {
        return joinPolicy;
    }

    public Long getDefaultJoinRoleId() {
        return defaultJoinRoleId;
    }

    public Long getOwnerUserId() {
        return ownerUserId;
    }

    public Long getCoverPhotoId() {
        return coverPhotoId;
    }

    public Instant getDeletedAt() {
        return deletedAt;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public Instant getUpdatedAt() {
        return updatedAt;
    }
}
