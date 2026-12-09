package scene.auth;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.security.MessageDigest;
import java.time.Duration;
import java.time.Instant;
import java.util.UUID;
import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.Generated;
import org.jspecify.annotations.Nullable;

/**
 * 기기 하나의 로그인 (ADR-008). Access 토큰은 {@link #publicId}로 이 행을 가리킨다.
 * Refresh 토큰은 행을 더하지 않고 이 행의 현재 · 직전 해시를 바꾼다.
 *
 * <p>회전 · 로그아웃은 이 행을 {@code SELECT … FOR UPDATE}로 잡은 트랜잭션에서만 바꾼다.
 */
@Entity
@Table(name = "login_sessions")
public class LoginSession {

    /** Refresh 토큰 수명. 회전할 때마다 새로 센다 */
    public static final Duration REFRESH_LIFETIME = Duration.ofDays(14);
    /** 세션 절대 수명. 회전해도 늘어나지 않는다 */
    public static final Duration SESSION_LIFETIME = Duration.ofDays(90);
    /** 직전 Refresh 토큰을 다시 받아 주는 시간 (응답을 못 받은 재시도 · 동시 요청) */
    public static final Duration REUSE_GRACE = Duration.ofSeconds(10);

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Generated
    @Column(nullable = false, insertable = false, updatable = false, unique = true)
    private UUID publicId;

    @Column(nullable = false, updatable = false)
    private Long userId;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, updatable = false, length = 10)
    private ClientType client;

    @Column(nullable = false)
    private byte[] refreshHash;

    private byte @Nullable [] previousRefreshHash;

    @Column(nullable = false)
    private Instant refreshedAt;

    @Column(nullable = false)
    private Instant refreshExpiresAt;

    @Column(nullable = false, updatable = false)
    private Instant expiresAt;

    private @Nullable Instant revokedAt;

    @Enumerated(EnumType.STRING)
    @Column(length = 20)
    private @Nullable RevokeReason revokeReason;

    @CreationTimestamp
    @Column(nullable = false, updatable = false)
    private Instant createdAt;

    protected LoginSession() {
    }

    private LoginSession(Long userId, ClientType client, byte[] refreshHash, Instant now) {
        this.userId = userId;
        this.client = client;
        this.refreshHash = refreshHash.clone();
        this.refreshedAt = now;
        this.expiresAt = now.plus(SESSION_LIFETIME);
        this.refreshExpiresAt = refreshExpiryFrom(now);
    }

    /** 로그인 성공. {@code refreshHash}는 첫 Refresh 토큰의 해시 */
    public static LoginSession start(Long userId, ClientType client, byte[] refreshHash, Instant now) {
        return new LoginSession(userId, client, refreshHash, now);
    }

    /** 이 해시를 가진 Refresh 토큰이 왔을 때 무엇을 할지. 세션 · 회원 상태 확인은 부르는 쪽이 먼저 한다 */
    public RefreshMatch match(byte[] hash, Instant now) {
        if (MessageDigest.isEqual(hash, refreshHash)) {
            return now.isBefore(refreshExpiresAt) ? RefreshMatch.CURRENT : RefreshMatch.EXPIRED;
        }
        if (previousRefreshHash != null && MessageDigest.isEqual(hash, previousRefreshHash)
                && !now.isAfter(refreshedAt.plus(REUSE_GRACE))) {
            return RefreshMatch.GRACE;
        }
        return RefreshMatch.REUSED;
    }

    /** 현재 토큰으로 회전: 직전 ← 현재, 현재 ← 새 해시. 만료는 새로 센다(절대 수명까지) */
    public void rotate(byte[] newHash, Instant now) {
        this.previousRefreshHash = refreshHash;
        this.refreshHash = newHash.clone();
        this.refreshedAt = now;
        this.refreshExpiresAt = refreshExpiryFrom(now);
    }

    /** 유예 안의 직전 토큰: 현재만 바꾼다. 직전 · 회전 시각은 그대로라 유예 창이 늘어나지 않는다 */
    public void reissueInGrace(byte[] newHash) {
        this.refreshHash = newHash.clone();
    }

    /** 현재 또는 직전 토큰인가 (로그아웃) */
    public boolean holds(byte[] hash) {
        return MessageDigest.isEqual(hash, refreshHash)
                || (previousRefreshHash != null && MessageDigest.isEqual(hash, previousRefreshHash));
    }

    public void revoke(RevokeReason reason, Instant now) {
        if (revokedAt == null) {
            this.revokedAt = now;
            this.revokeReason = reason;
        }
    }

    /** 끊겼거나 절대 수명이 지남 */
    public boolean isClosed(Instant now) {
        return revokedAt != null || !now.isBefore(expiresAt);
    }

    private Instant refreshExpiryFrom(Instant now) {
        Instant sliding = now.plus(REFRESH_LIFETIME);
        return sliding.isBefore(expiresAt) ? sliding : expiresAt;
    }

    public Long getId() {
        return id;
    }

    public UUID getPublicId() {
        return publicId;
    }

    public Long getUserId() {
        return userId;
    }

    public ClientType getClient() {
        return client;
    }

    public Instant getRefreshedAt() {
        return refreshedAt;
    }

    public Instant getRefreshExpiresAt() {
        return refreshExpiresAt;
    }

    public Instant getExpiresAt() {
        return expiresAt;
    }

    public @Nullable Instant getRevokedAt() {
        return revokedAt;
    }

    public @Nullable RevokeReason getRevokeReason() {
        return revokeReason;
    }

    public enum RefreshMatch {
        /** 지금 쓸 수 있는 토큰 → 회전 */
        CURRENT,
        /** 현재 토큰이지만 14일이 지남 → 다시 로그인 */
        EXPIRED,
        /** 10초 안의 직전 토큰 → 새 토큰 하나 더 */
        GRACE,
        /** 그 밖의 값 → 재사용으로 보고 세션을 끊음 */
        REUSED
    }
}
