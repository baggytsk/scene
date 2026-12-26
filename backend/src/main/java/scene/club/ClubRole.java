package scene.club;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.UUID;
import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.Generated;
import org.hibernate.annotations.UpdateTimestamp;

/**
 * 동아리의 역할 (ADR-002). 운영진 · 멤버 · 뷰어는 동아리를 만들 때 생기고, 이름을 바꿀 수 있다.
 * 여럿이 함께 쓰는 역할과 한 사람만 쓰는 매니저 역할({@code memberUserId})이 있다.
 */
@Entity
@Table(name = "club_roles")
public class ClubRole {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Generated
    @Column(nullable = false, insertable = false, updatable = false, unique = true)
    private UUID publicId;

    @Column(nullable = false, updatable = false)
    private Long clubId;

    @Column(nullable = false, length = 20)
    private String name;

    /** 동아리마다 하나인 운영진 역할. 지울 수 없고 가입 기본 역할이 될 수 없다 */
    @Column(nullable = false, updatable = false)
    private boolean staff;

    /** 이 역할을 혼자 쓰는 매니저. 비면 함께 쓰는 역할 */
    @Column(updatable = false)
    private Long memberUserId;

    @CreationTimestamp
    @Column(nullable = false, updatable = false)
    private Instant createdAt;

    @UpdateTimestamp
    @Column(nullable = false)
    private Instant updatedAt;

    protected ClubRole() {
    }

    public ClubRole(Long clubId, String name) {
        this.clubId = clubId;
        this.name = name;
    }

    static ClubRole staff(Long clubId, String name) {
        ClubRole role = new ClubRole(clubId, name);
        role.staff = true;
        return role;
    }

    static ClubRole manager(Long clubId, Long userId, String name) {
        ClubRole role = new ClubRole(clubId, name);
        role.memberUserId = userId;
        return role;
    }

    public void rename(String name) {
        this.name = name;
    }

    public Long getId() {
        return id;
    }

    public UUID getPublicId() {
        return publicId;
    }

    public Long getClubId() {
        return clubId;
    }

    public String getName() {
        return name;
    }

    public boolean isStaff() {
        return staff;
    }

    public Long getMemberUserId() {
        return memberUserId;
    }

    public boolean isManager() {
        return memberUserId != null;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public Instant getUpdatedAt() {
        return updatedAt;
    }
}
