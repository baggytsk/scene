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
import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.annotations.UpdateTimestamp;
import org.hibernate.type.SqlTypes;
import org.jspecify.annotations.Nullable;

/**
 * 멤버십 (ADR-001). 회원 × 동아리 한 쌍에 한 행. 다시 가입하면 같은 행을 다시 쓴다.
 * 역할은 활동 부원만 갖는다 (DB CHECK). 다른 동아리의 역할은 DB 복합 외래 키가 거부한다.
 * 상태 · 역할을 바꾸는 서비스는 이 행을 먼저 {@code SELECT … FOR UPDATE}로 잡고, 같은 트랜잭션에서 이력을 쓴다.
 */
@Entity
@Table(name = "club_memberships")
public class ClubMembership {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false, updatable = false)
    private Long clubId;

    @Column(nullable = false, updatable = false)
    private Long userId;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 10)
    private MembershipStatus status;

    private Long roleId;

    @Column(length = 12)
    private String nickname;

    @Column(length = 30)
    private String bio;

    /** 이 동아리에서만 쓰는 프로필 사진. 비우면 전역 사진 */
    private Long profilePhotoId;

    /** 기수 (1~999). 나가도 남아 다시 가입하면 이어진다 */
    @JdbcTypeCode(SqlTypes.SMALLINT)
    private Integer cohort;

    private Instant appliedAt;

    /** 가입 이유. 대기일 때만 (DB CHECK). 처리되면 비운다 */
    @Column(length = 100)
    private String applyReason;

    /** 가입 질문의 답 (JSON). 처리되면 비운다. 묻지 못한 신청은 비어 있고, 물을 질문이 없었으면 빈 목록 */
    @JdbcTypeCode(SqlTypes.JSON)
    private String applyAnswers;

    /** 마지막 신청 때 동의한 개인정보 제공 문구의 판 */
    @Column(length = 10)
    private String consentVersion;

    private Instant joinedAt;

    @Enumerated(EnumType.STRING)
    @Column(length = 10)
    private MembershipEndReason endReason;

    private Instant kickedAt;

    @CreationTimestamp
    @Column(nullable = false, updatable = false)
    private Instant createdAt;

    @UpdateTimestamp
    @Column(nullable = false)
    private Instant updatedAt;

    protected ClubMembership() {
    }

    private ClubMembership(Long clubId, Long userId, MembershipStatus status, Long roleId) {
        this.clubId = clubId;
        this.userId = userId;
        this.status = status;
        this.roleId = roleId;
    }

    /** 동아리를 만든 사람 (생성 3단계). 바로 활동 · 관리자 역할 */
    public static ClubMembership owner(Long clubId, Long userId, Long adminRoleId, Instant now) {
        ClubMembership m = new ClubMembership(clubId, userId, MembershipStatus.ACTIVE, adminRoleId);
        m.joinedAt = now;
        return m;
    }

    /** 가입 신청 (FN-68). 승인 전이라 역할이 없다 */
    public static ClubMembership applicant(Long clubId, Long userId, Instant now) {
        ClubMembership m = new ClubMembership(clubId, userId, MembershipStatus.PENDING, null);
        m.appliedAt = now;
        return m;
    }

    /** 끝난 멤버십(또는 만료된 신청)에서 다시 신청. 같은 행을 다시 쓴다 (ADR-001) */
    public void reapply(Instant now) {
        this.status = MembershipStatus.PENDING;
        this.roleId = null;
        this.endReason = null;
        this.appliedAt = now;
    }

    /** 이번 신청의 가입 이유 · 답과 동의 (예전 신청의 것은 남기지 않는다) */
    public void applyWith(@Nullable String reason, @Nullable String answers, String consentVersion) {
        this.applyReason = reason;
        this.applyAnswers = answers;
        this.consentVersion = consentVersion;
    }

    /** 승인 · 바로 가입: 활동 + 가입 기본 역할 */
    public void activate(Long roleId, Instant now) {
        this.status = MembershipStatus.ACTIVE;
        this.roleId = roleId;
        this.endReason = null;
        this.joinedAt = now;
        this.applyReason = null;
        this.applyAnswers = null;
    }

    /** 활동 아님으로. 역할은 비우고(이전 역할은 이력에), 강퇴면 그 시각을 남긴다 */
    public void end(MembershipEndReason reason, Instant now) {
        this.status = MembershipStatus.INACTIVE;
        this.roleId = null;
        this.endReason = reason;
        this.applyReason = null;
        this.applyAnswers = null;
        if (reason == MembershipEndReason.KICKED) {
            this.kickedAt = now;
        }
    }

    /** 내 동아리 프로필 통째로. 비우면(null) 전역 값을 쓴다 */
    public void changeProfile(@Nullable String nickname, @Nullable String bio) {
        this.nickname = nickname;
        this.bio = bio;
    }

    public void changeProfilePhoto(@Nullable Long photoId) {
        this.profilePhotoId = photoId;
    }

    public void changeCohort(@Nullable Integer cohort) {
        this.cohort = cohort;
    }

    /** 역할 지정 · 역할 지우기로 옮기기. 활동 부원만 */
    public void changeRole(Long roleId) {
        this.roleId = roleId;
    }

    /** 동아리 닉네임 · 소개. 비어 있는 값은 예전 값을 그대로 둔다 (재가입은 동아리 프로필 유지) */
    public void fillProfile(@Nullable String nickname, @Nullable String bio) {
        if (nickname != null) {
            this.nickname = nickname;
        }
        if (bio != null) {
            this.bio = bio;
        }
    }

    public Long getId() {
        return id;
    }

    public Long getClubId() {
        return clubId;
    }

    public Long getUserId() {
        return userId;
    }

    public MembershipStatus getStatus() {
        return status;
    }

    public Long getRoleId() {
        return roleId;
    }

    public String getNickname() {
        return nickname;
    }

    public String getBio() {
        return bio;
    }

    public @Nullable Long getProfilePhotoId() {
        return profilePhotoId;
    }

    public @Nullable Integer getCohort() {
        return cohort;
    }

    public Instant getAppliedAt() {
        return appliedAt;
    }

    public Instant getJoinedAt() {
        return joinedAt;
    }

    public MembershipEndReason getEndReason() {
        return endReason;
    }

    public Instant getKickedAt() {
        return kickedAt;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public Instant getUpdatedAt() {
        return updatedAt;
    }
}
