package scene.user;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.Objects;
import java.util.UUID;
import org.hibernate.annotations.CreationTimestamp;
import org.jspecify.annotations.Nullable;
import org.hibernate.annotations.Generated;
import org.hibernate.annotations.UpdateTimestamp;

/**
 * 서비스 회원 (ADR-001). 공개 영역 · 동아리 활동의 주체.
 * 밖으로 내보내는 ID는 {@link #publicId}이고, {@link #id}는 DB 안에서만 쓴다.
 */
@Entity
@Table(name = "users")
public class User {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    /** 공개 ID (UUIDv7). DB 기본값 uuidv7()이 만들고, 저장 직후 Hibernate가 읽어 온다 */
    @Generated
    @Column(nullable = false, insertable = false, updatable = false, unique = true)
    private UUID publicId;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private UserStatus status;

    @Column(length = 12)
    private String nickname;

    private Instant nicknameChangedAt;

    @Column(length = 30)
    private String bio;

    @Column(length = 20)
    private String realName;

    private Instant realNameCorrectedAt;

    private Instant realNameVerifiedAt;

    /** 붙인 공개 사진(photos.id). 비어 있으면 사진 없음 */
    private Long profilePhotoId;

    /** 알림 설정 (FN-34). 끄면 푸시만 가지 않는다 */
    @Column(nullable = false)
    private boolean pushEnabled = true;

    /** 탈퇴 신청 시각. 탈퇴 대기일 때만 있다. 신청 · 취소 · 완료는 SQL로 바꾼다 */
    @Column(insertable = false, updatable = false)
    private Instant withdrawalRequestedAt;

    @CreationTimestamp
    @Column(nullable = false, updatable = false)
    private Instant createdAt;

    @UpdateTimestamp
    @Column(nullable = false)
    private Instant updatedAt;

    /** JPA용. 코드에서는 {@link #signUp}을 쓴다 */
    protected User() {
    }

    private User(String nickname, @Nullable String realName, @Nullable String bio) {
        this.status = UserStatus.ACTIVE;
        this.nickname = Objects.requireNonNull(nickname, "nickname");
        this.realName = realName;
        this.bio = bio;
    }

    /**
     * 가입 화면(약관 · 프로필 입력)을 마친 회원. 규칙 검사 · 정규화는 요청에서 끝난 값이다.
     * 닉네임 변경 시각은 비워 둔다: 가입하자마자 오타를 고칠 수 있게 30일은 첫 변경부터 센다.
     */
    public static User signUp(String nickname, @Nullable String realName, @Nullable String bio) {
        return new User(nickname, realName, bio);
    }

    public static User signUp(String nickname) {
        return new User(nickname, null, null);
    }

    public void changeNickname(String nickname, Instant now) {
        this.nickname = Objects.requireNonNull(nickname, "nickname");
        this.nicknameChangedAt = now;
    }

    public void changePushEnabled(boolean pushEnabled) {
        this.pushEnabled = pushEnabled;
    }

    public void changeBio(@Nullable String bio) {
        this.bio = bio;
    }

    public void changeProfilePhoto(@Nullable Long photoId) {
        this.profilePhotoId = photoId;
    }

    /** 비어 있으면 넣고, 있으면 고친 시각을 남긴다 (한 번만 고칠 수 있는지는 서비스가 본다) */
    public void enterRealName(String realName, Instant now) {
        if (this.realName != null) {
            this.realNameCorrectedAt = now;
        }
        this.realName = Objects.requireNonNull(realName, "realName");
    }

    public Long getId() {
        return id;
    }

    public UUID getPublicId() {
        return publicId;
    }

    public UserStatus getStatus() {
        return status;
    }

    public Instant getWithdrawalRequestedAt() {
        return withdrawalRequestedAt;
    }

    public String getNickname() {
        return nickname;
    }

    public Instant getNicknameChangedAt() {
        return nicknameChangedAt;
    }

    public String getBio() {
        return bio;
    }

    public String getRealName() {
        return realName;
    }

    public Instant getRealNameCorrectedAt() {
        return realNameCorrectedAt;
    }

    public Instant getRealNameVerifiedAt() {
        return realNameVerifiedAt;
    }

    public @Nullable Long getProfilePhotoId() {
        return profilePhotoId;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public Instant getUpdatedAt() {
        return updatedAt;
    }

    public boolean isPushEnabled() {
        return pushEnabled;
    }
}
